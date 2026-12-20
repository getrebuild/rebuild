/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自定义工具类型注册表。新增自定义工具类型时实现 {@link CustomTool} 并通过 {@link #register} 注册即可。
 *
 * @author devezhao
 * @since 2026/12
 */
@Slf4j
public final class CustomToolRegistry {

    private static final Map<String, CustomTool> TOOLS = new LinkedHashMap<>();

    private CustomToolRegistry() {}

    /**
     * @param tool
     */
    public static void register(CustomTool tool) {
        TOOLS.put(tool.type(), tool);
        log.info("Custom tool type registered : {}", tool.type());
    }

    /**
     * @param type
     * @return
     */
    public static CustomTool get(String type) {
        return type == null ? null : TOOLS.get(type);
    }

    /**
     * @return 类型清单（供管理端动态表单）
     */
    public static JSONArray types() {
        JSONArray list = new JSONArray();
        for (CustomTool tool : TOOLS.values()) {
            JSONObject item = new JSONObject(true);
            item.put("type", tool.type());
            item.put("title", tool.title());
            item.put("configFields", tool.configFields());
            JSONArray templates = tool.templates();
            if (templates != null && !templates.isEmpty()) item.put("templates", templates);
            list.add(item);
        }
        return list;
    }
}
