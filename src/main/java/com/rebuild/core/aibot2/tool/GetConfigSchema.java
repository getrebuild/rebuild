/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.JsonSchemaValidator;
import com.rebuild.core.aibot2.ReferenceDocs;
import com.rebuild.core.service.trigger.ActionType;
import com.rebuild.core.support.i18n.Language;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * @author devezhao
 * @since 2026/8/16
 */
public class GetConfigSchema implements Tool {

    @Override
    public boolean isOnDemand() {
        return true;
    }

    @Override
    public String[] enabledByTools() {
        return new String[]{
                "BuildTrigger", "BuildApproval", "BuildAiflow", "BuildReportTemplate", "BuildTransform",
                "BuildChart", "BuildFilter", "BuildFormLayout", "BuildListLayout", "BuildNavMenu",
                "BuildMinAppPage", "BuildFrontJsCode", "ListConfigs", "ExportReport"
        };
    }

    private static final ConcurrentMap<String, String> CACHE = new ConcurrentHashMap<>();

    private static final String DEFS_PREFIX = "#/$defs/";

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String schema = args.getString("schema");
        if (StringUtils.isBlank(schema)) {
            throw new KnownToolException("schema 不能为空");
        }

        String actionType = StringUtils.trimToNull(args.getString("actionType"));
        boolean isTriggerSchema = JsonSchemaValidator.TRIGGER_CONFIG.equals(schema);
        String cacheKey;
        if (isTriggerSchema) {
            cacheKey = schema + (actionType == null ? ":index"
                    : ("*".equals(actionType) ? ":all" : ":" + actionType.toUpperCase()));
        } else {
            // actionType 仅对 trigger-config 有效
            actionType = null;
            cacheKey = schema;
        }

        final String finalActionType = actionType;
        String content = Application.devMode()
                ? getContent(schema, finalActionType)
                : CACHE.computeIfAbsent(cacheKey, k -> getContent(schema, finalActionType));
        if (StringUtils.isBlank(content)) {
            throw new KnownToolException("未知的 Schema : " + schema + "，可用值见本工具 schema 参数说明");
        }

        return content;
    }

    /**
     * 先取校验 Schema（json），无则取参考文档（md）。
     * trigger-config 按 actionType 裁剪：空=动作索引，*=完整 Schema，其余=对应动作定义
     *
     * @param schema
     * @param actionType
     * @return
     */
    private static String getContent(String schema, String actionType) {
        String content = JsonSchemaValidator.getSchemaContent(schema);
        if (StringUtils.isBlank(content)) content = ReferenceDocs.getContent(schema);
        if (StringUtils.isBlank(content) || !JsonSchemaValidator.TRIGGER_CONFIG.equals(schema)) {
            return content;
        }

        if (actionType == null) return buildTriggerIndex(content);
        if ("*".equals(actionType)) return content;
        return trimTriggerSchema(content, actionType);
    }

    /**
     * 构建 trigger-config 动作索引：公共字段 + 动作类型清单，不包含各动作的 actionContent 定义
     *
     * @param schemaContent
     * @return
     */
    private static String buildTriggerIndex(String schemaContent) {
        JSONObject root = JSON.parseObject(schemaContent);
        JSONObject allDefs = root.getJSONObject("$defs");

        JSONObject index = new JSONObject(true);
        for (Map.Entry<String, Object> e : root.entrySet()) {
            String key = e.getKey();
            if ("allOf".equals(key) || "$defs".equals(key)) continue;
            index.put(key, e.getValue());
        }

        JSONObject props = index.getJSONObject("properties");
        if (props != null) {
            JSONObject actionTypeProp = props.getJSONObject("actionType");
            if (actionTypeProp != null) {
                actionTypeProp.put("description",
                        "动作类型。actionContent 的结构随动作类型变化：确定动作类型后，用 actionType=该类型 再次获取本 Schema；actionType=\"*\" 获取全部动作定义");
            }
        }

        JSONArray actionTypes = new JSONArray();
        JSONArray allOf = root.getJSONArray("allOf");
        if (allOf != null) {
            for (Object o : allOf) {
                if (!(o instanceof JSONObject)) continue;
                JSONObject cond = (JSONObject) o;
                JSONObject ifObj = cond.getJSONObject("if");
                if (ifObj == null) continue;
                JSONObject ifProps = ifObj.getJSONObject("properties");
                if (ifProps == null) continue;
                JSONObject actionTypeProp = ifProps.getJSONObject("actionType");
                if (actionTypeProp == null) continue;

                String constVal = actionTypeProp.getString("const");
                if (constVal == null) continue;

                JSONObject item = new JSONObject(true);
                item.put("type", constVal);
                item.put("label", actionLabel(constVal));
                actionTypes.add(item);
            }
        }
        index.put("actionTypes", actionTypes);
        index.put("note", "本结果仅为动作类型索引，未包含各动作的 actionContent 定义。确定动作类型后传 actionType=该类型 获取对应定义，传 actionType=\"*\" 获取完整 Schema");

        JSONObject defs = new JSONObject(true);
        if (allDefs != null && allDefs.containsKey("advFilter")) {
            Object advFilter = allDefs.get("advFilter");
            defs.put("advFilter", advFilter);
            collectDefs(advFilter, allDefs, defs);
        }
        index.put("$defs", defs);

        return index.toJSONString();
    }

    private static String actionLabel(String actionType) {
        try {
            return Language.L(ActionType.valueOf(actionType));
        } catch (Exception ex) {
            return actionType;
        }
    }

    /**
     * 将 trigger-config Schema 裁剪为只保留指定动作类型的 actionContent 定义，减少返回体积
     *
     * @param schemaContent
     * @param actionType
     * @return
     */
    private static String trimTriggerSchema(String schemaContent, String actionType) {
        JSONObject root = JSON.parseObject(schemaContent);
        JSONArray allOf = root.getJSONArray("allOf");
        JSONObject matched = null;
        List<String> actionTypes = new ArrayList<>();
        if (allOf != null) {
            for (Object o : allOf) {
                if (!(o instanceof JSONObject)) continue;
                JSONObject cond = (JSONObject) o;
                JSONObject ifObj = cond.getJSONObject("if");
                if (ifObj == null) continue;
                JSONObject props = ifObj.getJSONObject("properties");
                if (props == null) continue;
                JSONObject actionTypeProp = props.getJSONObject("actionType");
                if (actionTypeProp == null) continue;

                String constVal = actionTypeProp.getString("const");
                if (constVal == null) continue;
                actionTypes.add(constVal);
                if (constVal.equalsIgnoreCase(actionType)) matched = cond;
            }
        }
        if (matched == null) {
            throw new KnownToolException("未知的 actionType : " + actionType + "，可用值: "
                    + StringUtils.join(actionTypes, ", "));
        }

        JSONObject filtered = new JSONObject(true);
        for (Map.Entry<String, Object> e : root.entrySet()) {
            String key = e.getKey();
            if ("allOf".equals(key) || "$defs".equals(key)) continue;
            filtered.put(key, e.getValue());
        }

        JSONArray matchedAllOf = new JSONArray();
        matchedAllOf.add(matched);
        filtered.put("allOf", matchedAllOf);

        JSONObject allDefs = root.getJSONObject("$defs");
        JSONObject usedDefs = new JSONObject(true);
        // 顶层属性中的 $ref（如 whenFilter -> advFilter）与命中分支引用的 $defs 一并保留
        collectDefs(root.getJSONObject("properties"), allDefs, usedDefs);
        collectDefs(matched, allDefs, usedDefs);
        filtered.put("$defs", usedDefs);

        return filtered.toJSONString();
    }

    /**
     * 递归收集 $ref 引用的 $defs（含传递引用）
     *
     * @param node
     * @param allDefs
     * @param collected
     */
    private static void collectDefs(Object node, JSONObject allDefs, JSONObject collected) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            for (Map.Entry<String, Object> e : obj.entrySet()) {
                if ("$ref".equals(e.getKey()) && e.getValue() instanceof String) {
                    String ref = (String) e.getValue();
                    if (!ref.startsWith(DEFS_PREFIX)) continue;

                    String defName = ref.substring(DEFS_PREFIX.length());
                    if (collected.containsKey(defName) || allDefs == null || !allDefs.containsKey(defName)) continue;

                    Object def = allDefs.get(defName);
                    collected.put(defName, def);
                    collectDefs(def, allDefs, collected);
                } else {
                    collectDefs(e.getValue(), allDefs, collected);
                }
            }
        } else if (node instanceof JSONArray) {
            for (Object item : (JSONArray) node) collectDefs(item, allDefs, collected);
        }
    }

}
