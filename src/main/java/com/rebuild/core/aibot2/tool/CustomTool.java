/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.apache.commons.lang3.StringUtils;

/**
 * 自定义工具类型契约。实现类固定工具的参数与操作逻辑，仅将配置字段（如目标数据库地址、账号等）
 * 交由用户按实例配置，一条配置对应一个独立工具（工具名 = 类型类名_自定义名称）。
 *
 * @author devezhao
 * @since 2026/12
 */
public interface CustomTool {

    // 密钥配置字段（与服务层加解密字段保持一致）
    String SECRET_KEY = "AibotDSSecret";

    /**
     * @return 类型标识，默认取实现类名
     */
    default String type() {
        return getClass().getSimpleName();
    }

    /**
     * @return 类型显示名
     */
    String title();

    /**
     * 用户需要配置的字段。每项包含 name/label/type(text|password|radio|select)/required/secret/options/default
     *
     * @return
     */
    JSONArray configFields();

    /**
     * 可选的配置模板（如常见数据库连接预设），每项包含 key/label/values
     *
     * @return
     */
    default JSONArray templates() {
        return null;
    }

    /**
     * 校验用户配置，通过返回 null，否则返回错误信息
     *
     * @param config
     * @return
     */
    default String validate(JSONObject config) {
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
                JSONArray options = field.getJSONArray("options");
                boolean matched = false;
                if (options != null) {
                    for (int j = 0; j < options.size(); j++) {
                        JSONObject option = options.getJSONObject(j);
                        if (option != null && value.equals(option.getString("value"))) {
                            matched = true;
                            break;
                        }
                    }
                }
                if (!matched) return label + "取值无效";
            }
        }
        return null;
    }

    /**
     * 生成给 AI 的工具定义 JSON（固定参数 schema + 描述）
     *
     * @param config 用户配置（已解密密钥）
     * @param toolName 完整工具名
     * @return
     */
    JSONObject definition(JSONObject config, String toolName);

    /**
     * 执行固定操作
     *
     * @param config 用户配置（已解密密钥）
     * @param arguments 模型传入参数（JSON）
     * @return
     * @throws Exception
     */
    Object execute(JSONObject config, String arguments) throws Exception;
}
