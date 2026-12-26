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
import com.rebuild.core.UserContextHolder;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.web.BaseController;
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
@RestController
@RequestMapping("/todo/")
public class TodoController extends BaseController {

    // 任务中心待办角标（伪过滤 ID，见 CommonOperatingController#filterBadge）
    public static final ID FILTER_BADGE = ID.valueOf("014-0490000000000001");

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
        JSONArray data = new JSONArray();
        for (TodoSource s : getSources()) {
            JSONObject item = new JSONObject(true);
            item.put("source", s.getSource());
            item.put("label", s.getLabel());
            item.put("icon", s.getIcon());
            item.put("count", s.count(user));
            data.add(item);
        }
        return RespBody.ok(data);
    }

    @GetMapping("items")
    public RespBody items(HttpServletRequest request) {
        ID user = getRequestUser(request);
        String source = getParameter(request, "source");
        int pageNo = Math.max(getIntParameter(request, "pageNo", 1), 1);
        int pageSize = Math.min(Math.max(getIntParameter(request, "pageSize", 20), 1), 100);

        if (StringUtils.isBlank(source) || "all".equals(source)) {
            return RespBody.ok(itemsAll(user, pageNo, pageSize));
        }

        TodoSource s = findSource(source);
        if (s == null) return RespBody.error("来源不存在");

        JSONObject res = s.items(user, pageNo, pageSize);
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

    // 全部来源：各取首页合并按时间排序
    private JSONObject itemsAll(ID user, int pageNo, int pageSize) {
        JSONArray merged = new JSONArray();
        List<TodoSource> sources = getSources();
        for (TodoSource s : sources) {
            JSONObject r = s.items(user, 1, 100);
            if (r == null) continue;
            JSONArray arr = r.getJSONArray("items");
            if (arr == null) continue;
            for (int i = 0; i < arr.size(); i++) {
                JSONObject it = arr.getJSONObject(i);
                it.put("source", s.getSource());
                it.put("sourceLabel", s.getLabel());
                merged.add(it);
            }
        }
        merged.sort(new Comparator<Object>() {
            @Override
            public int compare(Object o1, Object o2) {
                return Long.compare(timeOf((JSONObject) o1), timeOf((JSONObject) o2));
            }
        });

        int total = merged.size();
        JSONArray page = new JSONArray();
        int from = (pageNo - 1) * pageSize;
        for (int i = from; i < Math.min(from + pageSize, total); i++) {
            page.add(merged.get(i));
        }

        JSONObject res = new JSONObject(true);
        res.put("total", total);
        res.put("items", page);
        res.put("label", "全部");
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
        } catch (Exception ex) {
            return RespBody.error(CommonsUtils.getRootMessage(ex));
        }
        return RespBody.ok();
    }

    private static List<TodoSource> getSources() {
        Map<String, TodoSource> beans = Application.getContext().getBeansOfType(TodoSource.class);
        if (beans == null || beans.isEmpty()) return Collections.emptyList();
        List<TodoSource> list = new ArrayList<>(beans.values());
        Collections.sort(list, new Comparator<TodoSource>() {
            @Override
            public int compare(TodoSource o1, TodoSource o2) {
                return Integer.compare(o1.getOrder(), o2.getOrder());
            }
        });
        return list;
    }

    private static TodoSource findSource(String source) {
        for (TodoSource s : getSources()) {
            if (source.equals(s.getSource())) return s;
        }
        return null;
    }
}
