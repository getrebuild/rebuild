/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.todo;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.RespBody;
import com.rebuild.core.Application;
import com.rebuild.core.RebuildException;
import com.rebuild.core.UserContextHolder;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.web.BaseController;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 任务中心：聚合各来源的待处理事项。登录用户即可访问。
 *
 * @author RB
 * @since 4.6
 */
@Slf4j
@RestController
@RequestMapping("/todo/")
public class TodoController extends BaseController {

    // 任务中心待办角标（伪过滤 ID，见 CommonOperatingController#filterBadge）
    public static final ID FILTER_BADGE = ID.valueOf("014-0490000000000001");
    // 全部来源合并时单次向每个来源拉取的最大条数
    private static final int MAX_MERGE_FETCH = 1000;

    @GetMapping("home")
    public ModelAndView home() {
        return createModelAndView("/todo/home");
    }

    public static int countAll(ID user) {
        int count = 0;
        for (TodoSource s : getSources()) {
            count += Math.max(s.count(user), 0);
        }
        return count;
    }

    @GetMapping("sources")
    public RespBody sources(HttpServletRequest request) {
        ID user = getRequestUser(request);
        boolean done = "done".equals(getParameter(request, "state"));
        JSONArray data = new JSONArray();
        for (TodoSource s : getSources()) {
            JSONObject item = new JSONObject(true);
            item.put("source", s.getSource());
            item.put("label", s.getLabel());
            item.put("icon", s.getIcon());
            item.put("count", done ? s.doneCount(user) : s.count(user));
            data.add(item);
        }
        return RespBody.ok(data);
    }

    @GetMapping("items")
    public RespBody items(HttpServletRequest request) {
        ID user = getRequestUser(request);
        String source = getParameter(request, "source");
        boolean done = "done".equals(getParameter(request, "state"));
        int pageNo = Math.max(getIntParameter(request, "pageNo", 1), 1);
        int pageSize = Math.min(Math.max(getIntParameter(request, "pageSize", 20), 1), 100);

        if (StringUtils.isBlank(source) || "all".equals(source)) {
            return RespBody.ok(done ? itemsAllDone(user, pageNo, pageSize) : itemsAll(user, pageNo, pageSize));
        }

        TodoSource s = findSource(source);
        if (s == null) return RespBody.error("来源不存在");

        JSONObject res = done ? s.doneItems(user, pageNo, pageSize) : s.items(user, pageNo, pageSize);
        if (res == null) res = new JSONObject(true);
        JSONArray items = res.getJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject it = items.getJSONObject(i);
                it.put("source", s.getSource());
                it.put("sourceLabel", s.getLabel());
            }
        }
        res.put("source", s.getSource());
        res.put("label", s.getLabel());
        res.put("pageNo", pageNo);
        res.put("pageSize", pageSize);
        return RespBody.ok(res);
    }

    // 全部来源：取各来源覆盖当前页的条数合并按时间排序，total 取各来源真实总数
    private JSONObject itemsAll(ID user, int pageNo, int pageSize) {
        long fromLong = (long) (pageNo - 1) * pageSize;
        long need = fromLong + pageSize;
        boolean truncated = need > MAX_MERGE_FETCH;
        int fetch = (int) Math.min(need, MAX_MERGE_FETCH);
        JSONArray merged = new JSONArray();
        int total = 0;
        List<TodoSource> sources = getSources();
        for (TodoSource s : sources) {
            JSONObject r = s.items(user, 1, fetch);
            if (r == null) continue;
            JSONArray arr = r.getJSONArray("items");
            int sourceTotal = r.getIntValue("total");
            if (sourceTotal <= 0 && !CollectionUtils.isEmpty(arr)) sourceTotal = arr.size();
            total += Math.max(sourceTotal, 0);
            if (CollectionUtils.isEmpty(arr)) continue;
            for (int i = 0; i < arr.size(); i++) {
                JSONObject it = arr.getJSONObject(i);
                it.put("source", s.getSource());
                it.put("sourceLabel", s.getLabel());
                merged.add(it);
            }
        }
        merged.sort(Comparator.comparingLong(o -> timeOf((JSONObject) o)));

        JSONArray page = new JSONArray();
        if (fromLong < merged.size()) {
            int from = (int) fromLong;
            int to = Math.min(from + pageSize, merged.size());
            for (int i = from; i < to; i++) {
                page.add(merged.get(i));
            }
        }

        JSONObject res = new JSONObject(true);
        res.put("total", total);
        res.put("items", page);
        res.put("label", "全部");
        res.put("truncated", truncated);
        res.put("pageNo", pageNo);
        res.put("pageSize", pageSize);
        return res;
    }

    // 已处理：与 itemsAll 相同，但按处理时间倒序
    private JSONObject itemsAllDone(ID user, int pageNo, int pageSize) {
        long fromLong = (long) (pageNo - 1) * pageSize;
        long need = fromLong + pageSize;
        boolean truncated = need > MAX_MERGE_FETCH;
        int fetch = (int) Math.min(need, MAX_MERGE_FETCH);
        JSONArray merged = new JSONArray();
        int total = 0;
        for (TodoSource s : getSources()) {
            JSONObject r = s.doneItems(user, 1, fetch);
            if (r == null) continue;
            JSONArray arr = r.getJSONArray("items");
            int sourceTotal = r.getIntValue("total");
            if (sourceTotal <= 0 && !CollectionUtils.isEmpty(arr)) sourceTotal = arr.size();
            total += Math.max(sourceTotal, 0);
            if (CollectionUtils.isEmpty(arr)) continue;
            for (int i = 0; i < arr.size(); i++) {
                JSONObject it = arr.getJSONObject(i);
                it.put("source", s.getSource());
                it.put("sourceLabel", s.getLabel());
                merged.add(it);
            }
        }
        merged.sort((a, b) -> Long.compare(timeOf((JSONObject) b), timeOf((JSONObject) a)));

        JSONArray page = new JSONArray();
        if (fromLong < merged.size()) {
            int from = (int) fromLong;
            int to = Math.min(from + pageSize, merged.size());
            for (int i = from; i < to; i++) {
                page.add(merged.get(i));
            }
        }

        JSONObject res = new JSONObject(true);
        res.put("total", total);
        res.put("items", page);
        res.put("label", "全部");
        res.put("truncated", truncated);
        res.put("pageNo", pageNo);
        res.put("pageSize", pageSize);
        return res;
    }

    private static long timeOf(JSONObject item) {
        Object time = item == null ? null : item.get("time");
        if (time instanceof java.util.Date) return ((java.util.Date) time).getTime();
        if (time instanceof Number) return ((Number) time).longValue();
        return 0L;
    }

    @GetMapping("trace")
    public RespBody trace(HttpServletRequest request) {
        ID user = getRequestUser(request);
        String source = getParameter(request, "source");
        String id = getParameter(request, "id");
        if (StringUtils.isBlank(source) || StringUtils.isBlank(id)) return RespBody.error("参数无效");

        TodoSource s = findSource(source);
        if (s == null) return RespBody.error("来源不存在");
        try {
            JSONObject res = s.trace(user, id);
            if (res == null) return RespBody.error("该事项暂不支持查看详情");
            return RespBody.ok(res);
        } catch (RebuildException ex) {
            String msg = StringUtils.defaultIfBlank(CommonsUtils.getRootMessage(ex), "操作失败");
            log.warn("Todo trace failed : {} {} - {}", source, id, msg);
            return RespBody.error(msg);
        } catch (Exception ex) {
            log.error("Todo trace error : {} {}", source, id, ex);
            return RespBody.error("加载失败，请稍后重试");
        }
    }

    @PostMapping("action")
    public RespBody action(@RequestBody JSONObject data) {
        String source = data.getString("source");
        String id = data.getString("id");
        String action = data.getString("action");
        if (StringUtils.isBlank(source) || StringUtils.isBlank(id) || StringUtils.isBlank(action)) {
            return RespBody.error("参数无效");
        }

        TodoSource s = findSource(source);
        if (s == null) return RespBody.error("来源不存在");
        try {
            s.action(UserContextHolder.getUser(), id, action, data);
        } catch (RebuildException ex) {
            String msg = StringUtils.defaultIfBlank(CommonsUtils.getRootMessage(ex), "操作失败");
            log.warn("Todo action failed : {} {} {} - {}", source, id, action, msg);
            return RespBody.error(msg);
        } catch (Exception ex) {
            log.error("Todo action error : {} {} {}", source, id, action, ex);
            return RespBody.error("操作失败，请稍后重试");
        }
        return RespBody.ok();
    }

    private static List<TodoSource> getSources() {
        Map<String, TodoSource> beans = Application.getContext().getBeansOfType(TodoSource.class);
        if (MapUtils.isEmpty(beans)) return Collections.emptyList();
        List<TodoSource> list = new ArrayList<>(beans.values());
        list.sort(Comparator.comparingInt(TodoSource::getOrder));
        return list;
    }

    private static TodoSource findSource(String source) {
        for (TodoSource s : getSources()) {
            if (source.equals(s.getSource())) return s;
        }
        return null;
    }
}
