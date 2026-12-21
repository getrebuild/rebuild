/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.dialect.FieldType;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.general.PickListManager;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.MetadataSorter;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * @author devezhao
 * @since 2026/7/10
 */
@Slf4j
public class ListEntities implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    // 对 AI 无用的字段属性，移除以节省 token，其余属性一律保留
    private static final String[] FIELD_NOISE_PROPS = {"queryable", "repeatable", "ref", "stateClass"};

    private static final String RELATIONS_MESSAGE = "以上为当前用户可见的全部实体及其引用关系，"
            + "凡涉及实体之间关联的分析、查询、绘图、配置均可直接据此进行，无需再逐个查询实体";

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String name = args.getString("name");
        if (StringUtils.isNotBlank(name)) return getEntityMeta(name);

        return listEntities(args.getBooleanValue("relations"), args.getString("keyword"));
    }

    /**
     * 获取指定实体的元数据（含字段定义），支持逗号分隔一次查询多个
     *
     * @param entityIdent
     * @return
     */
    private JSONObject getEntityMeta(String entityIdent) {
        String[] idents = StringUtils.split(entityIdent, ",，;；");

        if (idents.length == 1) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "entity"},
                    new Object[]{"ok", buildEntityMeta(idents[0])});
        }

        JSONArray entities = new JSONArray();
        for (String ident : idents) entities.add(buildEntityMeta(ident));
        return JSONUtils.toJSONObject(
                new String[]{"status", "entities"},
                new Object[]{"ok", entities});
    }

    /**
     * 构建单个实体的元数据
     *
     * @param entityIdent
     * @return
     */
    private JSONObject buildEntityMeta(String entityIdent) {
        entityIdent = entityIdent.trim();

        Entity entity = ToolHelper.resolveEntity(entityIdent);
        if (entity == null) entity = matchEntityByKeyword(entityIdent);
        if (entity == null) {
            throw new KnownToolException("未知实体 : " + entityIdent + ToolHelper.suggestEntity(entityIdent));
        }

        // 口径与 listEntities 的过滤保持一致，否则非管理员可绕过列表直接取得组织实体的全部字段定义
        if (!isEntityVisible(entity, UserHelper.isAdmin(UserContextHolder.getUser()))) {
            throw new KnownToolException("实体 [" + entityIdent + "] 为系统/组织实体，仅管理员可查看其字段定义");
        }

        JSONObject entityJson = EasyMetaFactory.toJSON(entity);
        // 去掉与 name/label 重复或对模型无用的属性，节省 token
        entityJson.remove("entityLabel");
        entityJson.remove("entityCode");
        entityJson.remove("icon");
        entityJson.remove("entity");
        entityJson.put("name", entity.getName());
        entityJson.put("label", EasyMetaFactory.getLabel(entity));

        JSONArray fields = new JSONArray();
        JSONArray commonsFields = new JSONArray();
        for (Field field : entity.getFields()) {
            if (MetadataHelper.isSystemField(field)) continue;

            // 公共字段（创建人/时间、所属用户/部门、审批相关）各实体结构一致，只列名不展开定义
            if (MetadataHelper.isCommonsField(field)) {
                commonsFields.add(field.getName());
                continue;
            }

            JSONObject fieldJson = EasyMetaFactory.toJSON(field);
            for (String prop : FIELD_NOISE_PROPS) fieldJson.remove(prop);
            // 默认值多为 true 的布尔属性只保留非常规值（required/readonly），语义不变但结果更小
            fieldJson.remove("nullable");
            fieldJson.remove("updatable");
            fieldJson.remove("creatable");
            fieldJson.put("name", field.getName());
            fieldJson.put("label", EasyMetaFactory.getLabel(field));
            DisplayType dt = EasyMetaFactory.valueOf(field).getDisplayType();
            fieldJson.put("type", dt.name());
            if (!field.isNullable()) fieldJson.put("required", true);
            if (!field.isUpdatable()) fieldJson.put("readonly", true);

            String formatHint = ToolHelper.fieldFormatHint(field);
            if (formatHint != null) fieldJson.put("format", formatHint);

            if (field.getType() == FieldType.REFERENCE || field.getType() == FieldType.REFERENCE_LIST) {
                Entity refEntity = field.getReferenceEntity();
                fieldJson.put("referenceEntity", refEntity.getName());
            }

            // 选项字段的可选值列表（PICKLIST 项含 id、MULTISELECT 项含 mask，均可直接用于保存）
            if (dt == DisplayType.PICKLIST || dt == DisplayType.MULTISELECT) {
                JSONArray options = new JSONArray();
                for (ConfigBean e : PickListManager.instance.getPickListRaw(field, false)) {
                    JSONObject option = new JSONObject(true);
                    if (dt == DisplayType.PICKLIST) option.put("id", e.getID("id").toString());
                    else option.put("mask", e.getLong("mask"));
                    option.put("text", e.getString("text"));
                    option.put("default", e.getBoolean("default"));
                    options.add(option);
                }
                if (!options.isEmpty()) fieldJson.put("options", options);
            }

            fields.add(fieldJson);
        }
        entityJson.put("fields", fields);
        if (!commonsFields.isEmpty()) entityJson.put("commonsFields", commonsFields);

        Entity mainEntity = entity.getMainEntity();
        if (mainEntity != null) {
            entityJson.put("mainEntity", mainEntity.getName());
        }

        if (entity.getDetailEntity() != null) {
            JSONArray details = new JSONArray();
            for (Entity de : MetadataSorter.sortDetailEntities(entity)) {
                JSONObject deJson = EasyMetaFactory.toJSON(de);
                deJson.remove("entityLabel");
                deJson.remove("entityCode");
                deJson.remove("icon");
                deJson.remove("entity");
                deJson.remove("mainEntityLabel");
                deJson.put("name", de.getName());
                deJson.put("label", EasyMetaFactory.getLabel(de));
                details.add(deJson);
            }
            entityJson.put("detailEntities", details);
        }

        return entityJson;
    }

    /**
     * 精确匹配失败时按关键字模糊匹配，唯一命中直接返回，多个命中要求模型询问用户
     *
     * @param keyword
     * @return
     */
    private Entity matchEntityByKeyword(String keyword) {
        boolean isAdmin = UserHelper.isAdmin(UserContextHolder.getUser());
        List<Entity> matches = new ArrayList<>();
        for (Entity e : MetadataHelper.getEntities()) {
            if (!isEntityVisible(e, isAdmin)) continue;
            if (e.getMainEntity() != null) continue;
            if (matchesKeyword(e, keyword)) matches.add(e);
        }
        if (matches.size() == 1) return matches.get(0);
        if (matches.size() > 1) {
            JSONArray list = new JSONArray();
            for (Entity e : matches) {
                list.add(JSONUtils.toJSONObject(
                        new String[]{"name", "label"},
                        new Object[]{e.getName(), EasyMetaFactory.getLabel(e)}));
            }
            throw new KnownToolException("「" + keyword + "」匹配到多个实体 : " + list.toJSONString()
                    + "。请将候选列表转述给用户并询问具体是哪一个，由用户选择后再继续，禁止自行决定");
        }
        return null;
    }

    /**
     * 列出所有业务实体（管理员额外返回用户/部门/角色/团队等组织实体）
     *
     * @param relations 是否一并返回实体间的引用关系
     * @param keyword 按名称/标签/说明筛选实体，为空返回全部
     * @return
     */
    private JSONObject listEntities(boolean relations, String keyword) {
        boolean isAdmin = UserHelper.isAdmin(UserContextHolder.getUser());
        String kw = StringUtils.trimToNull(keyword);

        JSONArray list = new JSONArray();
        for (Entity e : MetadataHelper.getEntities()) {
            if (!isEntityVisible(e, isAdmin)) continue;
            if (e.getMainEntity() != null) continue;
            if (kw != null && !matchesKeyword(e, kw)) continue;

            JSONObject item = new JSONObject(true);
            item.put("name", e.getName());
            item.put("label", EasyMetaFactory.getLabel(e));
            item.put("comments", StringUtils.defaultIfBlank(EasyMetaFactory.valueOf(e).getComments(), ""));
            if (relations) item.put("refs", buildRefs(e));

            if (e.getDetailEntity() != null) {
                JSONArray details = new JSONArray();
                for (Entity de : MetadataSorter.sortDetailEntities(e)) {
                    JSONObject deItem = new JSONObject(true);
                    deItem.put("name", de.getName());
                    deItem.put("label", EasyMetaFactory.getLabel(de));
                    deItem.put("comments", StringUtils.defaultIfBlank(EasyMetaFactory.valueOf(de).getComments(), ""));
                    if (relations) deItem.put("refs", buildRefs(de));
                    details.add(deItem);
                }
                item.put("detailEntities", details);
            }

            list.add(item);
        }

        if (relations) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "entities", "message"},
                    new Object[]{"ok", list, RELATIONS_MESSAGE});
        }
        return JSONUtils.toJSONObject(
                new String[]{"status", "entities"},
                new Object[]{"ok", list});
    }

    /**
     * 实体名称/标签/说明（含明细实体）是否包含关键字
     *
     * @param e
     * @param keyword
     * @return
     */
    private static boolean matchesKeyword(Entity e, String keyword) {
        if (containsKeyword(e, keyword)) return true;

        if (e.getDetailEntity() != null) {
            for (Entity de : MetadataSorter.sortDetailEntities(e)) {
                if (containsKeyword(de, keyword)) return true;
            }
        }
        return false;
    }

    private static boolean containsKeyword(Entity e, String keyword) {
        if (StringUtils.containsIgnoreCase(e.getName(), keyword)) return true;
        if (StringUtils.containsIgnoreCase(EasyMetaFactory.getLabel(e), keyword)) return true;
        return StringUtils.containsIgnoreCase(EasyMetaFactory.valueOf(e).getComments(), keyword);
    }

    /**
     * 实体的引用关系（字段名 → 被引用实体名），不含创建人、所属部门、审批等公共字段
     *
     * @param entity
     * @return
     */
    private static JSONObject buildRefs(Entity entity) {
        JSONObject refs = new JSONObject(true);
        for (Field field : entity.getFields()) {
            if (MetadataHelper.isCommonsField(field)) continue;
            if (field.getType() != FieldType.REFERENCE && field.getType() != FieldType.REFERENCE_LIST) continue;

            Entity refEntity = field.getReferenceEntity();
            if (refEntity != null) refs.put(field.getName(), refEntity.getName());
        }
        return refs;
    }

    /**
     * 实体是否对当前用户可见。业务实体全部可见，用户/部门/角色/团队等组织实体仅管理员可见
     *
     * @param e
     * @param isAdmin
     * @return
     */
    private static boolean isEntityVisible(Entity e, boolean isAdmin) {
        return MetadataHelper.isBusinessEntity(e) || (isAdmin && MetadataHelper.isBizzEntity(e));
    }

}
