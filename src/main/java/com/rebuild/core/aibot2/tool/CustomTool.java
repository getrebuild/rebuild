/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.openai.models.chat.completions.ChatCompletionTool;
import org.apache.commons.lang3.StringUtils;

/**
 * 自定义工具类型基类。实现类固定工具的参数与操作逻辑，仅将配置字段（如目标数据库地址、账号等）
 * 交由用户按实例配置，一条配置对应一个独立工具（工具名 = 类型类名_自定义名称）。
 * 运行时每条配置绑定一个实例，实现类直接覆写 {@link Tool} 的能力属性方法
 * （如 {@link #isNeedConfirm()} 通过 {@link #getConfig()} 读取自身配置）。
 * 注册的原型实例未绑定配置（{@link #getConfig()} 为 null），仅用于类型清单与配置校验；
 * {@link #title()}、{@link #configFields()}、{@link #templates()}、{@link #validate(JSONObject)}
 * 会在原型上被调用，不得依赖 {@link #getConfig()}。
 *
 * @author devezhao
 * @since 2026/12
 */
public abstract class CustomTool extends RbvTool {

    // 密钥配置字段（与服务层加解密字段保持一致）
    public static final String SECRET_KEY = "AibotDSSecret";

    private ID configId;
    private String toolName;
    private String suffix;
    private JSONObject config;
    private boolean disabled;

    /**
     * @param toolType
     * @param suffix
     * @return 完整工具名：类型类名_用户自定义名称
     */
    public static String toolName(String toolType, String suffix) {
        return toolType + "_" + suffix;
    }

    /**
     * 绑定实例配置，由 {@link CustomToolRegistry} 创建实例时调用
     *
     * @param configId
     * @param toolName
     * @param suffix
     * @param config
     * @param disabled
     */
    void bind(ID configId, String toolName, String suffix, JSONObject config, boolean disabled) {
        this.configId = configId;
        this.toolName = toolName;
        this.suffix = suffix;
        this.config = config;
        this.disabled = disabled;
    }

    public ID getConfigId() {
        return configId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getSuffix() {
        return suffix;
    }

    /**
     * @return 本实例绑定的配置；未绑定的原型实例返回 null
     */
    public JSONObject getConfig() {
        return config;
    }

    public boolean isDisabled() {
        return disabled;
    }

    /**
     * @param key
     * @return 本实例配置的布尔属性，未配置返回 null
     */
    public Boolean attr(String key) {
        JSONObject conf = getConfig();
        if (conf == null) return null;
        Object value = conf.get(key);
        return value instanceof Boolean ? (Boolean) value : null;
    }

    /**
     * @param key
     * @param def
     * @return 本实例配置的布尔属性，未配置时返回默认值
     */
    public boolean attrBoolean(String key, boolean def) {
        Boolean value = attr(key);
        return value != null ? value : def;
    }

    /**
     * @return 类型标识，默认取实现类名
     */
    public String type() {
        return getClass().getSimpleName();
    }

    /**
     * @return 类型显示名
     */
    public abstract String title();

    /**
     * 用户需要配置的字段。每项包含 name/label/type(text|password|radio|select|textarea)/required/secret/options/default/placeholder
     *
     * @return
     */
    public abstract JSONArray configFields();

    /**
     * 可选的配置模板（如常见数据库连接预设），每项包含 key/label/values
     *
     * @return
     */
    public JSONArray templates() {
        return null;
    }

    /**
     * 校验用户配置，通过返回 null，否则返回错误信息
     *
     * @param config
     * @return
     */
    public String validate(JSONObject config) {
        for (String key : new String[]{"anonymous", "needConfirm"}) {
            Object value = config.get(key);
            if (value != null && !(value instanceof Boolean)) return "工具属性取值无效";
        }

        JSONArray fields = configFields();
        if (fields == null) return null;

        for (int i = 0; i < fields.size(); i++) {
            JSONObject field = fields.getJSONObject(i);
            if (field == null) continue;

            String name = field.getString("name");
            if (StringUtils.isBlank(name)) continue;

            String label = StringUtils.defaultIfBlank(field.getString("label"), name);
            Object raw = config.get(name);
            String value = raw == null ? null : String.valueOf(raw).trim();
            if (field.getBooleanValue("required") && StringUtils.isBlank(value)) {
                return "请填写" + label;
            }
            if (StringUtils.isBlank(value)) continue;

            String type = field.getString("type");
            if ("radio".equals(type) || "select".equals(type)) {
                if (!hasOption(field.getJSONArray("options"), value)) return label + "取值无效";
            }
        }
        return null;
    }

    public static boolean hasOption(JSONArray options, String value) {
        if (options == null) return false;
        for (int i = 0; i < options.size(); i++) {
            JSONObject option = options.getJSONObject(i);
            if (option != null && value != null && value.equals(option.getString("value"))) return true;
        }
        return false;
    }

    @Override
    public ChatCompletionTool def() {
        return Tool.buildTool(getToolJson());
    }

    @Override
    public Object tool(String arguments) throws Exception {
        return execute(getConfig(), arguments);
    }

    JSONObject getToolJson() {
        JSONObject json = definition(getConfig(), getToolName());
        if (json == null) throw new ToolException("Tool definition cannot be null");

        JSONObject function = json.getJSONObject("function");
        if (function == null) throw new ToolException("Tool definition function cannot be null");
        function.put("name", getToolName());
        if (ToolDefs.isNeedConfirm(getToolName(), this)) ConfirmSupport.decorate(json);
        return json;
    }

    /**
     * 生成给 AI 的工具定义 JSON（固定参数 schema + 描述）
     *
     * @param config 用户配置（已解密密钥）
     * @param toolName 完整工具名
     * @return
     */
    public abstract JSONObject definition(JSONObject config, String toolName);

    /**
     * 执行固定操作
     *
     * @param config 用户配置（已解密密钥）
     * @param arguments 模型传入参数（JSON）
     * @return
     * @throws Exception
     */
    public abstract Object execute(JSONObject config, String arguments) throws Exception;
}
