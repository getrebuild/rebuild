/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSONObject;
import com.openai.core.JsonValue;
import com.openai.models.FunctionDefinition;
import com.openai.models.FunctionParameters;
import com.openai.models.chat.completions.ChatCompletionFunctionTool;
import com.openai.models.chat.completions.ChatCompletionTool;
import org.springframework.util.Assert;

/**
 * @author Zixin
 * @since 2025/4/19
 */
public interface Tool {

    /**
     * 可匿名（公开访问）
     *
     * @return
     */
    default boolean isAnonymous() {
        return false;
    }

    /**
     * 需批准（二次确认）
     *
     * @return
     */
    default boolean isNeedConfirm() {
        return false;
    }

    /**
     * 按需加载
     *
     * @return
     */
    default boolean isOnDemand() {
        return false;
    }

    /**
     * 依赖启用的上游工具名称：任一上游工具启用时本工具自动启用，
     * 不单独展示与开关，也不受智能体工具白名单约束；返回 null 表示普通工具
     *
     * @return
     */
    default String[] enabledByTools() {
        return null;
    }

    /**
     * 定义
     *
     * @return
     */
    default ChatCompletionTool def() {
        String toolName = getClass().getSimpleName();
        JSONObject json = ToolDefs.getToolJson(toolName);
        Assert.notNull(json, "Tool definition cannot be null");
        return buildTool(json);
    }

    /**
     * JSON 工具定义转 ChatCompletionTool
     *
     * @param json
     * @return
     */
    static ChatCompletionTool buildTool(JSONObject json) {
        JSONObject funcJson = json.getJSONObject("function");
        JSONObject paramsJson = funcJson.getJSONObject("parameters");

        FunctionParameters.Builder paramsBuilder = FunctionParameters.builder();
        for (String key : paramsJson.keySet()) {
            paramsBuilder.putAdditionalProperty(key, JsonValue.from(paramsJson.get(key)));
        }

        FunctionDefinition fnDef = FunctionDefinition.builder()
                .name(funcJson.getString("name"))
                .description(funcJson.getString("description"))
                .parameters(paramsBuilder.build())
                .build();

        return ChatCompletionTool.ofFunction(
                ChatCompletionFunctionTool.builder()
                        .function(fnDef)
                        .build());
    }

    /**
     * 执行
     *
     * @param arguments
     * @return
     * @throws Exception
     */
    Object tool(String arguments) throws Exception;

}
