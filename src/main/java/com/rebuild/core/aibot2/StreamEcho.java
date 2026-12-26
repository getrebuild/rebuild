/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.PrintWriter;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 流式输出支持
 *
 * @author devezhao
 * @since 2025/4/12
 */
public class StreamEcho {

    private static final Set<ID> INTERRUPTED_CHATS = new CopyOnWriteArraySet<>();

    /**
     * @param text
     * @param writer
     */
    public static void text(String text, PrintWriter writer) {
        echo(text, writer, null);
    }

    /**
     * @param error
     * @param writer
     */
    public static void error(String error, PrintWriter writer) {
        echo(error, writer, null, true);
    }

    /**
     * @param error
     * @param errorCode
     * @param writer
     */
    public static void error(String error, String errorCode, PrintWriter writer) {
        JSONObject o = JSONUtils.toJSONObject("error", error);
        if (StringUtils.isNotBlank(errorCode)) o.put("errorCode", errorCode);
        writeEcho(o, writer);
    }

    /**
     * @param content
     * @param writer
     * @param type `_reasoning` `_chatid` `_tool` `_images` 前端有对应渲染逻辑
     */
    public static void echo(String content, PrintWriter writer, String type) {
        echo(content, writer, type, false);
    }

    /**
     * @param content
     * @param writer
     * @param type
     * @param isError
     */
    static void echo(String content, PrintWriter writer, String type, boolean isError) {
        JSONObject o = JSONUtils.toJSONObject(isError ? "error" : "content", content);
        if (type != null) o.put("type", type);
        writeEcho(o, writer);
    }

    private static void writeEcho(JSONObject o, PrintWriter writer) {
        String echo = String.format("data: %s\n\n", o);
        writer.write(echo);
        writer.flush();
    }

    /**
     * @param chatid
     * @return
     */
    public static boolean isInterrupted(ID chatid) {
        return INTERRUPTED_CHATS.remove(chatid);
    }

    /**
     * 只查询中断状态，不消费标记（供协作子任务检查父会话是否已停止）
     *
     * @param chatid
     * @return
     */
    public static boolean peekInterrupt(ID chatid) {
        return INTERRUPTED_CHATS.contains(chatid);
    }

    /**
     * @param chatid
     * @return
     */
    public static boolean setInterrupt(ID chatid) {
        return INTERRUPTED_CHATS.add(chatid);
    }

    /**
     * 清除残留中断标志（流开始时调用，防止上一条消息的中断误伤下一条）
     *
     * @param chatid
     */
    public static void clearInterrupt(ID chatid) {
        INTERRUPTED_CHATS.remove(chatid);
    }
}
