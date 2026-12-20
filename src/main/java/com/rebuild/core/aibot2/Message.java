/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.utils.JSONUtils;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.io.Serializable;

/**
 * AI/用户消息
 *
 * @author devezhao
 * @since 2025/11/1
 */
@Getter
public class Message implements Serializable {
    private static final long serialVersionUID = 5985250499303228749L;

    public static final String ROLE_SYSTEM = "system";
    public static final String ROLE_USER = "user";
    public static final String ROLE_AI = "assistant";

    private final String role;
    private final String content;
    private final String reasoning;
    private final String error;

    // 本轮回答过程中的工具调用与结果（仅持久化供恢复时重建上下文，不用于展示）
    private JSONArray toolHistory;
    // 知识库检索命中的图片，随回答展示
    private JSONArray images;
    // 本轮回答引用的知识库页面（知识库名称与页面标题），随回答展示
    private JSONArray sources;

    private ID userReqChatid;
    private JSON userReqJson;

    /**
     * @param role
     * @param content
     * @param reasoning
     * @param error
     * @param chatRequest
     */
    protected Message(String role, String content, String reasoning, String error, ChatRequest chatRequest) {
        this(role, content, reasoning, error,
                chatRequest == null ? null : chatRequest.getChatid(),
                chatRequest == null ? null : chatRequest.getReqJson());
    }

    /**
     * @param role
     * @param content
     * @param reasoning
     * @param error
     * @param userReqChatid
     * @param userReqJson
     */
    protected Message(String role, String content, String reasoning, String error, ID userReqChatid, JSON userReqJson) {
        this.role = role;
        this.content = content;
        this.reasoning = reasoning;
        this.error = error;
        this.userReqChatid = userReqChatid;
        this.userReqJson = userReqJson;
    }

    protected Message(String role, String content, String reasoning, String error, ChatRequest chatRequest, JSONArray toolHistory) {
        this(role, content, reasoning, error, chatRequest, toolHistory, null);
    }

    protected Message(String role, String content, String reasoning, String error, ChatRequest chatRequest,
                      JSONArray toolHistory, JSONArray images) {
        this(role, content, reasoning, error, chatRequest, toolHistory, images, null);
    }

    protected Message(String role, String content, String reasoning, String error, ChatRequest chatRequest,
                      JSONArray toolHistory, JSONArray images, JSONArray sources) {
        this(role, content, reasoning, error, chatRequest);
        this.toolHistory = toolHistory;
        this.images = images;
        this.sources = sources;
    }

    protected Message(String role, String content, String reasoning, String error, ID userReqChatid, JSON userReqJson, JSONArray toolHistory) {
        this(role, content, reasoning, error, userReqChatid, userReqJson, toolHistory, null);
    }

    protected Message(String role, String content, String reasoning, String error, ID userReqChatid, JSON userReqJson,
                      JSONArray toolHistory, JSONArray images) {
        this(role, content, reasoning, error, userReqChatid, userReqJson, toolHistory, images, null);
    }

    protected Message(String role, String content, String reasoning, String error, ID userReqChatid, JSON userReqJson,
                      JSONArray toolHistory, JSONArray images, JSONArray sources) {
        this(role, content, reasoning, error, userReqChatid, userReqJson);
        this.toolHistory = toolHistory;
        this.images = images;
        this.sources = sources;
    }

    /**
     * @return
     */
    public JSONObject toSimpleJSON() {
        JSONObject o = JSONUtils.toJSONObject(
                new String[]{"role", "content"}, new Object[]{role, content});
        if (error != null) o.put("error", error);
        return o;
    }

    /**
     * @return
     */
    public JSONObject toJSON() {
        JSONObject d;
        if (Message.ROLE_USER.equals(role) && userReqJson != null) {
            d = (JSONObject) JSONUtils.clone(userReqJson);
            // 计划模式已下线，忽略旧客户端或历史消息中的相关字段
            d.remove("planMode");
            d.remove("planConfirmed");
        } else {
            d = toSimpleJSON();
            if (reasoning != null) d.put("reasoning", reasoning);
            if (toolHistory != null) d.put("toolHistory", toolHistory);
            if (images != null && !images.isEmpty()) d.put("images", images);
            if (sources != null && !sources.isEmpty()) d.put("sources", sources);
        }

        d.put("_chatid", userReqChatid);
        return d;
    }

    /**
     * @param error
     * @return
     */
    public static JSON error(String error) {
        return JSONUtils.toJSONObject("error", StringUtils.defaultIfBlank(error, "UnknowError"));
    }
}
