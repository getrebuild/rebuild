/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.service.query.ParseHelper;
import com.rebuild.utils.CommonsUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/7/20
 */
@Slf4j
public class QueryRecords implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String entityName = args.getString("entity");
        if (StringUtils.isBlank(entityName)) {
            throw new KnownToolException("实体名称不能为空");
        }

        Entity entity = ToolHelper.resolveEntity(entityName);
        if (entity == null) {
            throw new KnownToolException("未知实体 : " + entityName + ToolHelper.suggestEntity(entityName));
        }

        String name = args.getString("name");
        JSONArray filter = args.getJSONArray("filter");
        String equation = args.getString("equation");
        String fields = args.getString("fields");
        String sort = args.getString("sort");
        int limit = args.getIntValue("limit");
        if (limit < 1) limit = DEFAULT_LIMIT;
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        int pageNo = args.getIntValue("pageNo");
        if (pageNo < 1) pageNo = 1;

        // 构建查询字段列表（同时收集无效字段名）
        JSONArray invalidFields = new JSONArray();
        List<String> queryFields = ToolHelper.buildQueryFields(entity, fields, invalidFields);
        if (!invalidFields.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Object o : invalidFields) {
                names.add(((JSONObject) o).getString("name"));
            }
            throw new KnownToolException("查询字段中存在无效字段 : " + ToolHelper.joinErrors(names)
                    + "。请使用 ListEntities 返回的真实字段名");
        }
        Field primaryField = entity.getPrimaryField();
        Field nameField = entity.getNameField();

        String orderBy = buildOrderBy(entity, sort);
        int offset = (pageNo - 1) * limit;

        JSONObject result;
        if (StringUtils.isNotBlank(name)) {
            result = queryByName(entity, primaryField, nameField, queryFields, name, limit, offset, orderBy);
        } else if (!CollectionUtils.isEmpty(filter)) {
            result = queryByFilter(entity, primaryField, nameField, queryFields, filter, equation, limit, offset, orderBy);
        } else {
            result = queryList(entity, primaryField, nameField, queryFields, limit, offset, orderBy);
        }

        return result;
    }

    /**
     * 按名称/编号模糊匹配（优先使用系统配置的快速查询字段，未配置则使用名称字段 + SERIES 字段）
     */
    private JSONObject queryByName(Entity entity, Field primaryField, Field nameField,
                                   List<String> queryFields, String name, int limit, int offset, String orderBy) {
        Set<String> searchFields = ParseHelper.buildQuickFields(entity, null);

        // 未配置快速查询字段时，使用名称字段 + SERIES 字段作为 fallback
        if (searchFields.isEmpty()) {
            if (nameField != null) {
                searchFields.add(nameField.getName());
            }
            for (Field f : entity.getFields()) {
                if (MetadataHelper.isSystemField(f)) continue;
                if (EasyMetaFactory.getDisplayType(f) == DisplayType.SERIES) {
                    searchFields.add(f.getName());
                }
            }
        }

        if (searchFields.isEmpty()) {
            throw new KnownToolException("该实体没有可搜索的名称或编号字段");
        }

        String fieldsSql = ToolHelper.buildFieldsSql(primaryField, nameField, queryFields);
        String likeValue = "'%" + CommonsUtils.escapeSql(name) + "%'";
        StringBuilder whereClause = new StringBuilder();
        int i = 0;
        for (String fieldName : searchFields) {
            if (i > 0) whereClause.append(" or ");
            whereClause.append(fieldName).append(" like ").append(likeValue);
            i++;
        }

        String sql = String.format("select %s from %s where %s%s",
                fieldsSql, entity.getName(), whereClause, orderBy);

        Object[][] results = Application.createQuery(sql).setLimit(limit, offset).array();
        JSONArray records = new JSONArray();
        for (Object[] row : results) {
            records.add(ToolHelper.buildRecordJson(entity, primaryField, nameField, queryFields, row));
        }

        return buildResult(entity, records, limit, offset, whereClause.toString());
    }

    /**
     * 按字段条件过滤查询（使用 AdvFilterParser 解析条件）
     */
    private JSONObject queryByFilter(Entity entity, Field primaryField, Field nameField,
                                     List<String> queryFields, JSONArray filter, String equation, int limit, int offset, String orderBy) {
        String whereClause;
        try {
            whereClause = ToolHelper.parseFilterToWhere(entity, filter, equation);
        } catch (KnownToolException ex) {
            throw ex;  // parseFilterToWhere 已包装了清晰的错误消息
        } catch (Exception ex) {
            throw new KnownToolException("过滤条件解析失败 : " + CommonsUtils.getRootMessage(ex), ex);
        }

        if (StringUtils.isBlank(whereClause)) {
            throw new KnownToolException("过滤条件无效，请检查字段名和操作符是否正确");
        }

        String fieldsSql = ToolHelper.buildFieldsSql(primaryField, nameField, queryFields);
        String sql = String.format("select %s from %s where %s%s",
                fieldsSql, entity.getName(), whereClause, orderBy);

        Object[][] results = Application.createQuery(sql).setLimit(limit, offset).array();
        JSONArray records = new JSONArray();
        for (Object[] row : results) {
            records.add(ToolHelper.buildRecordJson(entity, primaryField, nameField, queryFields, row));
        }

        return buildResult(entity, records, limit, offset, whereClause);
    }

    /**
     * 返回记录列表
     */
    private JSONObject queryList(Entity entity, Field primaryField, Field nameField,
                                List<String> queryFields, int limit, int offset, String orderBy) {
        String fieldsSql = ToolHelper.buildFieldsSql(primaryField, nameField, queryFields);
        String sql = String.format("select %s from %s%s", fieldsSql, entity.getName(), orderBy);

        Object[][] results = Application.createQuery(sql)
                .setLimit(limit, offset)
                .array();

        JSONArray records = new JSONArray();
        for (Object[] row : results) {
            records.add(ToolHelper.buildRecordJson(entity, primaryField, nameField, queryFields, row));
        }

        return buildResult(entity, records, limit, offset, null);
    }

    /**
     * 构建排序子句。格式：字段名:asc 或 字段名:desc，默认 modifiedOn:desc
     */
    private String buildOrderBy(Entity entity, String sort) {
        if (StringUtils.isBlank(sort)) {
            return entity.containsField("modifiedOn") ? " order by modifiedOn desc" : "";
        }

        String[] parts = sort.split(":");
        String sortField = parts[0].trim();
        String direction = parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim()) ? "asc" : "desc";

        // 支持字段名或中文标签
        Field sortFieldResolved = ToolHelper.resolveField(entity, sortField);
        return " order by " + sortFieldResolved.getName() + " " + direction;
    }

    /**
     * 构建统一响应结果，包含真实总数和分页信息
     */
    private JSONObject buildResult(Entity entity, JSONArray records, int limit, int offset, String whereClause) {
        String countSql = whereClause != null
                ? String.format("select count(%s) from %s where %s",
                    entity.getPrimaryField().getName(), entity.getName(), whereClause)
                : String.format("select count(%s) from %s",
                    entity.getPrimaryField().getName(), entity.getName());

        int totalCount = records.size();
        try {
            Object[] countResult = Application.createQuery(countSql).unique();
            if (!ArrayUtils.isEmpty(countResult) && countResult[0] instanceof Number) {
                totalCount = ((Number) countResult[0]).intValue();
            }
        } catch (Exception ex) {
            log.warn("Failed to count total for {}", entity.getName(), ex);
        }

        boolean hasMore = offset + records.size() < totalCount;

        JSONObject ret = new JSONObject();
        ret.put("status", "ok");
        ret.put("entity", entity.getName());
        ret.put("entityLabel", EasyMetaFactory.getLabel(entity));
        Field nameField = entity.getNameField();
        if (nameField != null && !nameField.getName().equals(entity.getPrimaryField().getName())) {
            ret.put("nameField", nameField.getName());
            ret.put("nameFieldLabel", EasyMetaFactory.getLabel(nameField));
        }
        ret.put("total", totalCount);
        ret.put("hasMore", hasMore);
        ret.put("records", records);
        return ret;
    }

}
