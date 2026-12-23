/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.persist4j.Query;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.ChatManager;
import com.rebuild.core.privileges.UserService;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * @author devezhao
 * @since 2026/12/20
 */
public class HistoryChats implements Tool {

    @Override
    public boolean isOnDemand() {
        return true;
    }

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    @Override
    public Object tool(String arguments) throws Exception {
        ID user = UserContextHolder.getUser();
        if (user == null || UserService.SYSTEM_USER.equals(user) || UserService.AIBOT_USER.equals(user)) {
            throw new KnownToolException("仅支持登录用户查询本人的历史对话");
        }
        final JSONObject args = JSON.parseObject(arguments);
        return doList(user, args);
    }

    /**
     * 检索当前用户的历史会话（按标题和摘要匹配关键词）
     */
    private Object doList(ID user, JSONObject args) {
        String keyword = StringUtils.trimToNull(args.getString("keyword"));
        Date startDate = parseDate(args.getString("startDate"), "startDate");
        Date endDate = parseDate(args.getString("endDate"), "endDate");
        if (startDate != null && endDate != null && startDate.after(endDate)) {
            throw new KnownToolException("开始日期不能晚于结束日期");
        }

        int pageNo = args.getIntValue("pageNo");
        if (pageNo < 1) pageNo = 1;
        int limit = args.getIntValue("limit");
        if (limit < 1) limit = DEFAULT_LIMIT;
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;

        StringBuilder where = new StringBuilder("createdBy = ? and ").append(ChatManager.VISIBLE_WHERE);
        List<Object> params = new ArrayList<>();
        params.add(user);
        if (startDate != null) {
            where.append(" and modifiedOn >= ?");
            params.add(CalendarUtils.clearTime(startDate));
        }
        if (endDate != null) {
            where.append(" and modifiedOn < ?");
            params.add(CalendarUtils.addDay(endDate, 1));
        }
        if (keyword != null) {
            where.append(" and (subject like ? or summary like ?)");
            String like = "%" + keyword + "%";
            params.add(like);
            params.add(like);
        }

        Query countQuery = Application.createQueryNoFilter("select count(chatId) from AibotChat where " + where);
        for (int i = 0; i < params.size(); i++) countQuery.setParameter(i + 1, params.get(i));
        long total = ((Number) countQuery.unique()[0]).longValue();

        Query listQuery = Application.createQueryNoFilter(
                "select chatId,subject,summary,modifiedOn from AibotChat where " + where
                        + " order by modifiedOn desc");
        for (int i = 0; i < params.size(); i++) listQuery.setParameter(i + 1, params.get(i));
        Object[][] array = listQuery.setLimit(limit, (pageNo - 1) * limit).array();

        JSONArray items = new JSONArray();
        for (Object[] o : array) {
            JSONObject item = new JSONObject(true);
            item.put("chatid", ((ID) o[0]).toLiteral());
            item.put("subject", o[1]);
            item.put("summary", parseSummaryShort(o[2]));
            item.put("modifiedOn", formatDate((Date) o[3]));
            items.add(item);
        }

        JSONObject result = new JSONObject(true);
        result.put("status", "ok");
        result.put("total", total);
        result.put("pageNo", pageNo);
        result.put("limit", limit);
        result.put("items", items);
        if (items.isEmpty()) {
            result.put("message", "未找到匹配的历史对话，可尝试调整关键词或时间范围");
        }
        return result;
    }

    private Date parseDate(String value, String paramName) {
        if (StringUtils.isBlank(value)) return null;
        Date date = null;
        try {
            date = CalendarUtils.parse(value.trim(), "yyyy-MM-dd");
        } catch (Exception ignored) {
        }
        if (date == null) {
            throw new KnownToolException(paramName + " 日期格式无效，应为 yyyy-MM-dd: " + value);
        }
        return date;
    }

    private String parseSummaryShort(Object summary) {
        if (summary == null) return null;
        String s = summary.toString();
        if (!JSONUtils.wellFormat(s)) return null;
        try {
            JSON parsed = JSONUtils.parseSafe(s);
            if (parsed instanceof JSONObject) {
                return StringUtils.trimToNull(((JSONObject) parsed).getString("short"));
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String formatDate(Date date) {
        return date == null ? null : CalendarUtils.getUTCDateTimeFormat().format(date);
    }
}
