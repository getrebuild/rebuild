/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.openai.models.chat.completions.ChatCompletionTool;

/**
 * 一条自定义工具配置绑定成的运行时工具实例
 *
 * @author devezhao
 * @since 2026/12
 */
public class CustomToolInstance implements Tool {

    private final ID configId;
    private final String toolName;
    private final String suffix;
    private final CustomTool customTool;
    private final JSONObject config;
    private final boolean disabled;

    public CustomToolInstance(
            ID configId, String toolName, String suffix, CustomTool customTool, JSONObject config, boolean disabled) {
        this.configId = configId;
        this.toolName = toolName;
        this.suffix = suffix;
        this.customTool = customTool;
        this.config = config;
        this.disabled = disabled;
    }

    /**
     * @param toolType
     * @param suffix
     * @return 完整工具名：类型类名_用户自定义名称
     */
    public static String toolName(String toolType, String suffix) {
        return toolType + "_" + suffix;
    }

    @Override
    public ChatCompletionTool def() {
        return Tool.buildTool(getToolJson());
    }

    @Override
    public Object tool(String arguments) throws Exception {
        return customTool.execute(config, arguments);
    }

    JSONObject getToolJson() {
        JSONObject json = customTool.definition(config, toolName);
        if (json == null) throw new ToolException("Tool definition cannot be null");

        JSONObject function = json.getJSONObject("function");
        if (function == null) throw new ToolException("Tool definition function cannot be null");
        function.put("name", toolName);
        if (isConfirmable()) ConfirmableTool.decorate(json, (ConfirmableTool) customTool);
        return json;
    }

    boolean isConfirmable() {
        return customTool instanceof ConfirmableTool
                && ((ConfirmableTool) customTool).confirmable(config);
    }

    public ID getConfigId() {
        return configId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getToolType() {
        return customTool.type();
    }

    public String getSuffix() {
        return suffix;
    }

    public CustomTool getCustomTool() {
        return customTool;
    }

    public JSONObject getConfig() {
        return config;
    }

    public boolean isDisabled() {
        return disabled;
    }
}
