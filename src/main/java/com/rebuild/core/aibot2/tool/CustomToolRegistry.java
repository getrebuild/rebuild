/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Constructor;
import org.apache.commons.collections4.CollectionUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自定义工具类型注册表。新增自定义工具类型时继承 {@link CustomTool}
 * 并通过 {@link #register} 注册即可。
 *
 * @author devezhao
 * @since 2026/12
 */
@Slf4j
public final class CustomToolRegistry {

    private static final Map<String, CustomTool> TOOLS = new LinkedHashMap<>();
    private static final Map<String, Constructor<? extends CustomTool>> CONSTRUCTORS = new LinkedHashMap<>();

    private CustomToolRegistry() {}

    /**
     * 注册类型原型，运行时按每条配置创建绑定该配置的独立实例
     *
     * @param tool
     */
    public static void register(CustomTool tool) {
        TOOLS.put(tool.type(), tool);
        try {
            Constructor<? extends CustomTool> ctor = tool.getClass().getDeclaredConstructor();
            ctor.setAccessible(true);
            CONSTRUCTORS.put(tool.type(), ctor);
        } catch (NoSuchMethodException ex) {
            log.error("Custom tool requires a no-arg constructor : {}", tool.type(), ex);
        }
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
     * 按配置创建工具实例并绑定配置
     *
     * @param prototype 类型原型
     * @param configId
     * @param toolName
     * @param suffix
     * @param config
     * @param disabled
     * @return 失败返回 null
     */
    public static CustomTool newInstance(
            CustomTool prototype, ID configId, String toolName, String suffix, JSONObject config, boolean disabled) {
        Constructor<? extends CustomTool> ctor = CONSTRUCTORS.get(prototype.type());
        if (ctor == null) return null;

        try {
            CustomTool instance = ctor.newInstance();
            instance.bind(configId, toolName, suffix, config, disabled);
            return instance;
        } catch (Exception ex) {
            log.error("Unable to create custom tool instance : {} ({})", prototype.type(), configId, ex);
            return null;
        }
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
            item.put("testable", tool instanceof TestableCustomTool);
            JSONArray templates = tool.templates();
            if (!CollectionUtils.isEmpty(templates)) item.put("templates", templates);
            list.add(item);
        }
        return list;
    }
}
