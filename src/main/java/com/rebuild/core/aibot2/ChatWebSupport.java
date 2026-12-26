/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 聊天接口公共处理：初始化数据组装、同步/流式执行与反馈落库
 *
 * @author devezhao
 * @since 2026/12
 */
@Slf4j
public final class ChatWebSupport {

    private ChatWebSupport() {}

    /**
     * 会话消息转前端 JSON，剔除非展示字段并按需隐藏思考过程
     *
     * @param chat
     * @param hideReasoning
     * @return
     */
    public static JSONArray messagesJson(Chat chat, boolean hideReasoning) {
        JSONArray messages = new JSONArray();
        chat.getMessages().forEach(m -> {
            JSONObject j = m.toJSON();
            j.remove("toolHistory");
            if (hideReasoning) j.remove("reasoning");
            messages.add(j);
        });
        return messages;
    }

    /**
     * @param user
     * @return
     */
    public static String greeting(ID user) {
        return user == null ? Language.L("我们要做什么？") : Language.L("%s，我们要做什么？", UserHelper.getName(user));
    }

    /**
     * @param content
     * @return
     */
    public static JSONObject aiMessage(String content) {
        return JSONUtils.toJSONObject(
                new String[]{"role", "content"},
                new Object[]{"ai", content});
    }

    /**
     * @param suggests 每行一个推荐问题
     * @return 无有效内容返回 null
     */
    public static JSONArray parseSuggestions(String suggests) {
        if (StringUtils.isBlank(suggests)) return null;
        JSONArray suggestQuestions = new JSONArray();
        for (String line : suggests.split("\n")) {
            String q = line.trim();
            if (!q.isEmpty()) suggestQuestions.add(q);
        }
        return suggestQuestions.isEmpty() ? null : suggestQuestions;
    }

    /**
     * @param chatid
     * @param messages
     * @param suggestQuestions 可为 null
     * @return
     */
    public static JSONObject initData(ID chatid, JSONArray messages, JSONArray suggestQuestions) {
        JSONObject data = JSONUtils.toJSONObject(
                new String[]{"_chatid", "messages"}, new Object[]{chatid, messages});
        if (suggestQuestions != null) data.put("suggestQuestions", suggestQuestions);
        return data;
    }

    /**
     * @param reqJson
     * @param chatid
     * @return
     */
    public static ChatRequest newChatRequest(JSONObject reqJson, ID chatid) {
        reqJson.put("sendTime", System.currentTimeMillis());
        return new ChatRequest(reqJson, chatid);
    }

    /**
     * @param chatid
     * @param type
     * @param comment
     * @return
     */
    public static boolean saveFeedback(ID chatid, String type, String comment) {
        return ChatManager.getChat(chatid).chatLogger().feedback(type, comment);
    }

    /**
     * 同步对话执行并输出 JSON 响应
     *
     * @param chat
     * @param chatRequest
     * @param resp
     * @throws IOException
     */
    public static void post(Chat chat, ChatRequest chatRequest, HttpServletResponse resp) throws IOException {
        if (!chat.tryBeginRun()) {
            ServletUtils.writeJson(resp,
                    Message.error(Language.L("会话正在处理中，请稍后再试")).toJSONString());
            return;
        }

        try {
            Message respMessage = chat.post(chatRequest);
            JSONObject respJson = respMessage.toJSON();
            respJson.remove("toolHistory");
            if (chat.isPublicChat() && chat.getAgent() != null && chat.getAgent().isHideReasoning()) respJson.remove("reasoning");
            ServletUtils.writeJson(resp, respJson.toJSONString());
        } catch (Throwable ex) {
            log.error("chat-post", ex);
            String errorMsg = ModelErrors.userMessage(ex);
            ServletUtils.writeJson(resp, Message.error(errorMsg, errorCodeOf(ex)).toJSONString());

            // 错误落库
            try {
                chat.completionError(errorMsg, chatRequest);
            } catch (Exception e) {
                log.warn("Failed to save error message for chat", e);
            }
        } finally {
            chat.endRun();
        }
    }

    /**
     * 流式对话执行
     *
     * @param chat
     * @param chatRequest
     * @param resp
     * @param logTag 异常日志标记
     * @throws IOException
     */
    public static void stream(Chat chat, ChatRequest chatRequest, HttpServletResponse resp, String logTag) throws IOException {
        if (!chat.tryBeginRun()) {
            StreamEcho.error(Language.L("会话正在处理中，请稍后再试"), resp.getWriter());
            return;
        }

        try {
            chat.stream(chatRequest, resp);
        } catch (Throwable ex) {
            log.error(logTag, ex);
            String errorMsg = ModelErrors.userMessage(ex);
            try {
                StreamEcho.error(errorMsg, errorCodeOf(ex), resp.getWriter());
            } catch (Exception ignored) {
                // writer 可能已关闭
            }

            // 错误落库
            try {
                chat.completionError(errorMsg, chatRequest);
            } catch (Exception e) {
                log.warn("Failed to save error message for chat", e);
            }
        } finally {
            chat.endRun();
        }
    }

    private static String errorCodeOf(Throwable ex) {
        for (int i = 0; ex != null && i < 10; i++, ex = ex.getCause()) {
            if (ex instanceof AiBotException) {
                String code = ((AiBotException) ex).getCode();
                if (code != null) return code;
            }
        }
        return null;
    }
}
