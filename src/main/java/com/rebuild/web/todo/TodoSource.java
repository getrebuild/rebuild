/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.todo;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.apache.commons.lang3.StringUtils;

/**
 * 任务中心待处理来源扩展接口。实现类声明为 Spring Bean 即自动出现在任务中心，无需修改页面与接口。
 *
 * @author RB
 * @since 4.6
 */
public interface TodoSource {

    /**
     * 任务中心待处理通知的统一文案，各来源发送通知时调用
     *
     * @param sourceLabel 来源名称
     * @param subject 事项
     * @param detail 说明
     * @return
     */
    static String noticeText(String sourceLabel, String subject, String detail) {
        if (StringUtils.isBlank(sourceLabel)) sourceLabel = "任务中心";
        StringBuilder sb = new StringBuilder(sourceLabel);

        if (StringUtils.isNotBlank(subject)) {
            sb.append("「").append(subject).append("」");
        }
        String text = StringUtils.stripEnd(StringUtils.trimToEmpty(detail), "。.，,；;！!？?");
        sb.append("，").append(StringUtils.defaultIfBlank(text, "等待处理")).append("。请到任务中心处理。");
        return sb.toString();
    }

    /**
     * 来源标识，全局唯一
     *
     * @return
     */
    String getSource();

    /**
     * 来源名称
     *
     * @return
     */
    String getLabel();

    /**
     * 来源图标（mdi 名称）
     *
     * @return
     */
    default String getIcon() {
        return null;
    }

    /**
     * 来源展示顺序，小的在前
     *
     * @return
     */
    default int getOrder() {
        return 100;
    }

    /**
     * 当前用户的待处理数
     *
     * @param user
     * @return
     */
    int count(ID user);

    /**
     * 当前用户的待处理列表，须按 time 升序返回（「全部」来源按该顺序合并分页），total 为该来源真实总数
     *
     * @param user
     * @param pageNo
     * @param pageSize
     * @return { "total": n, "items": [item...] }
     */
    JSONObject items(ID user, int pageNo, int pageSize);

    /**
     * 当前用户的已处理数，用于任务中心「已处理」视图，不支持则返回 0
     *
     * @param user
     * @return
     */
    default int doneCount(ID user) {
        return 0;
    }

    /**
     * 当前用户的已处理列表，须按 time 降序返回（「全部」来源按该顺序合并分页），total 为该来源真实总数
     *
     * @param user
     * @param pageNo
     * @param pageSize
     * @return { "total": n, "items": [item...] }
     */
    default JSONObject doneItems(ID user, int pageNo, int pageSize) {
        JSONObject res = new JSONObject(true);
        res.put("total", 0);
        res.put("items", new JSONArray());
        return res;
    }

    /**
     * 查看条目详情轨迹（只读）。不支持则返回 null；无权限或不存在时抛出 {@link com.rebuild.core.RebuildException}
     *
     * @param user
     * @param itemId
     * @return
     */
    default JSONObject trace(ID user, String itemId) {
        return null;
    }

    /**
     * 执行条目上的动作。校验归属与并发冲突，失败抛出 {@link com.rebuild.core.RebuildException}
     *
     * @param user
     * @param itemId
     * @param action
     * @param params
     */
    void action(ID user, String itemId, String action, JSONObject params);
}
