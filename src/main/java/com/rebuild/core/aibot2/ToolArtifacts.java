/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.tool.ToolHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.service.approval.ApprovalState;
import com.rebuild.core.support.general.FieldValueHelper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具调用产出的结构化卡片，供前端渲染与消息持久化
 *
 * @author RB
 * @since 2026-12-15
 */
@Slf4j
public class ToolArtifacts {

    public static final String CARD_RECORDS = "records";
    public static final String CARD_RECORD_ACTION = "recordAction";

    private static final String TOOL_QUERY_RECORDS = "QueryRecords";
    private static final String TOOL_GET_RECORD = "GetRecord";
    private static final String TOOL_UPSERT_RECORD = "UpsertRecord";

    private static final int MAX_CARD_ROWS = 20;
    private static final int MAX_CELL_LENGTH = 60;

    private static final String FIELD_APPROVAL_STATE = "approvalState";
    private static final String FIELD_OWNING_USER = "owningUser";
    private static final String FIELD_MODIFIED_ON = "modifiedOn";

    /**
     * 将工具结果转为展示卡片，不支持的或无需卡片的结果返回 null
     *
     * @param toolName
     * @param toolResult
     * @return
     */
    public static JSONObject buildCard(String toolName, String toolResult) {
        JSONObject result = ToolHelper.parseObject(toolResult);
        if (result == null) return null;

        try {
            if (result.getBooleanValue("needConfirm")) return null;
            if (!"ok".equals(result.getString("status"))) return null;

            if (TOOL_QUERY_RECORDS.equals(toolName)) {
                JSONArray records = result.getJSONArray("records");
                if (records == null || records.isEmpty()) return null;

                List<String> ids = new ArrayList<>();
                for (int i = 0; i < records.size() && ids.size() < MAX_CARD_ROWS; i++) {
                    Object o = records.get(i);
                    if (!(o instanceof JSONObject)) continue;
                    String id = ((JSONObject) o).getString("id");
                    if (ID.isId(id)) ids.add(id);
                }
                return buildRecordsCard(result, ids);
            }
            if (TOOL_GET_RECORD.equals(toolName)) {
                JSONObject record = result.getJSONObject("record");
                if (record == null || record.isEmpty()) return null;
                String id = record.getString("id");
                return ID.isId(id) ? buildRecordsCard(result, Collections.singletonList(id)) : null;
            }
            if (TOOL_UPSERT_RECORD.equals(toolName)) return buildRecordActionCard(result);
        } catch (Exception ex) {
            log.warn("Cannot build tool card for {} : {}", toolName, ex.getMessage());
        }
        return null;
    }

    /**
     * 记录列表卡片，列固定为：名称字段、审批状态（实体有审批时）、所属用户、修改时间
     *
     * @param result 工具结果
     * @param ids 记录 ID（按展示顺序）
     * @return
     */
    private static JSONObject buildRecordsCard(JSONObject result, List<String> ids) {
        if (ids == null || ids.isEmpty()) return null;

        String entityName = result.getString("entity");
        Entity entity = resolveEntity(entityName);
        if (entity == null || !entity.isQueryable()) return null;

        boolean hasApproval = MetadataHelper.hasApprovalField(entity) && entity.containsField(FIELD_APPROVAL_STATE);
        boolean hasOwningUser = entity.containsField(FIELD_OWNING_USER);
        boolean hasModifiedOn = entity.containsField(FIELD_MODIFIED_ON);

        List<String> queryFields = new ArrayList<>();
        if (hasApproval) queryFields.add(FIELD_APPROVAL_STATE);
        if (hasOwningUser) queryFields.add(FIELD_OWNING_USER);
        if (hasModifiedOn) queryFields.add(FIELD_MODIFIED_ON);

        Map<String, JSONObject> queried = queryRecords(entity, queryFields, ids);
        List<JSONObject> useRecords = new ArrayList<>();
        for (String id : ids) {
            JSONObject record = queried.get(id);
            if (record != null) useRecords.add(record);
        }
        if (useRecords.isEmpty()) return null;

        List<String> columns = new ArrayList<>();
        String nameKey = null;
        for (JSONObject record : useRecords) {
            if (record.containsKey("name")) {
                nameKey = "name";
                break;
            }
        }
        if (nameKey == null) nameKey = "id";
        columns.add(nameKey);
        if (hasApproval) columns.add(FIELD_APPROVAL_STATE);
        if (hasOwningUser) columns.add(FIELD_OWNING_USER);
        if (hasModifiedOn) columns.add(FIELD_MODIFIED_ON);

        JSONArray columnsJson = new JSONArray();
        for (String key : columns) {
            JSONObject col = new JSONObject(true);
            col.put("key", key);
            col.put("label", "id".equals(key) ? "名称" : keyLabel(result, entity, key));
            columnsJson.add(col);
        }

        JSONArray rows = new JSONArray();
        for (JSONObject record : useRecords) {
            JSONObject row = new JSONObject(true);
            row.put("id", record.getString("id"));
            JSONObject cells = new JSONObject(true);
            for (String key : columns) {
                Object value = record.get(key);
                cells.put(key, FIELD_APPROVAL_STATE.equals(key) ? approvalStateName(value) : displayValue(value));
            }
            row.put("cells", cells);
            rows.add(row);
        }

        JSONObject card = new JSONObject(true);
        card.put("type", CARD_RECORDS);
        card.put("entity", entityName);
        card.put("entityLabel", StringUtils.defaultIfBlank(result.getString("entityLabel"), entityName));
        card.put("total", result.containsKey("total") ? result.getIntValue("total") : useRecords.size());
        card.put("columns", columnsJson);
        card.put("rows", rows);
        return card;
    }

    private static JSONObject buildRecordActionCard(JSONObject result) {
        String id = result.getString("id");

        JSONObject card = new JSONObject(true);
        card.put("type", CARD_RECORD_ACTION);
        card.put("action", result.getString("action"));
        card.put("id", id);
        if (ID.isId(id)) {
            try {
                card.put("name", FieldValueHelper.getLabelNotry(ID.valueOf(id)));
            } catch (Exception ignored) {
                // 记录已删除等情况忽略
            }
        }
        return card;
    }

    /**
     * 按记录 ID 查询卡片所需字段，仅返回当前用户可读的记录
     *
     * @param entity
     * @param queryFields
     * @param ids
     * @return id -> record JSON
     */
    private static Map<String, JSONObject> queryRecords(Entity entity, List<String> queryFields, List<String> ids) {
        Map<String, JSONObject> records = new HashMap<>();

        StringBuilder in = new StringBuilder();
        for (String id : ids) {
            if (!ID.isId(id)) continue;
            if (in.length() > 0) in.append(",");
            in.append("'").append(id).append("'");
        }
        if (in.length() == 0) return records;

        Field primaryField = entity.getPrimaryField();
        Field nameField = entity.getNameField();
        String fieldsSql = ToolHelper.buildFieldsSql(primaryField, nameField, queryFields);
        String sql = String.format("select %s from %s where %s in (%s)",
                fieldsSql, entity.getName(), primaryField.getName(), in.toString());

        Object[][] rows = Application.createQuery(sql).array();
        for (Object[] row : rows) {
            JSONObject record = ToolHelper.buildRecordJson(entity, primaryField, nameField, queryFields, row);
            records.put(((ID) row[0]).toLiteral(), record);
        }
        return records;
    }

    private static Entity resolveEntity(String entityName) {
        if (StringUtils.isBlank(entityName) || !MetadataHelper.containsEntity(entityName)) return null;
        return MetadataHelper.getEntity(entityName);
    }

    private static String keyLabel(JSONObject result, Entity entity, String key) {
        if ("name".equals(key)) {
            String nameFieldLabel = StringUtils.trimToNull(result.getString("nameFieldLabel"));
            if (nameFieldLabel != null) return nameFieldLabel;
        }
        return fieldLabel(entity, key);
    }

    private static String fieldLabel(Entity entity, String fieldName) {
        if (entity != null && entity.containsField(fieldName)) {
            try {
                return EasyMetaFactory.getLabel(entity.getField(fieldName));
            } catch (Exception ignored) {
                // 忽略元数据异常，回退字段名
            }
        }
        return fieldName;
    }

    private static String approvalStateName(Object value) {
        if (value == null) return "";
        int state;
        if (value instanceof Number) state = ((Number) value).intValue();
        else {
            try {
                state = Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ex) {
                return String.valueOf(value);
            }
        }
        if (state <= 1) return "";
        try {
            ApprovalState as = (ApprovalState) ApprovalState.valueOf(state);
            return as == null ? "" : as.getName();
        } catch (Exception ex) {
            return String.valueOf(value);
        }
    }

    private static String displayValue(Object value) {
        if (value == null) return "";
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return StringUtils.abbreviate(String.valueOf(value), MAX_CELL_LENGTH);
        }
        if (value instanceof JSONObject) {
            JSONObject o = (JSONObject) value;
            String text = o.getString("text");
            if (text == null) text = o.getString("label");
            if (text == null) text = o.getString("name");
            return StringUtils.abbreviate(text != null ? text : JSON.toJSONString(value), MAX_CELL_LENGTH);
        }
        if (value instanceof JSONArray) {
            List<String> parts = new ArrayList<>();
            for (Object item : (JSONArray) value) {
                if (parts.size() >= 3) break;
                if (item instanceof JSONObject) {
                    JSONObject o = (JSONObject) item;
                    String text = o.getString("text");
                    if (text == null) text = o.getString("label");
                    if (text == null) text = o.getString("name");
                    parts.add(text != null ? text : JSON.toJSONString(item));
                } else {
                    parts.add(displayValue(item));
                }
            }
            return StringUtils.abbreviate(String.join(", ", parts), MAX_CELL_LENGTH);
        }
        return StringUtils.abbreviate(String.valueOf(value), MAX_CELL_LENGTH);
    }
}
