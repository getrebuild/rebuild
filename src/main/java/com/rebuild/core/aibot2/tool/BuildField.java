/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.configuration.general.PickListService;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.metadata.impl.EasyFieldConfigProps;
import com.rebuild.core.metadata.impl.Field2Schema;
import com.rebuild.core.privileges.AdminGuard;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/8/10
 */
@Slf4j
public class BuildField implements Tool, AdminGuard {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    // 允许通过 AI 创建的字段类型
    private static final Set<DisplayType> ALLOWED_TYPES = EnumSet.of(
            DisplayType.TEXT, DisplayType.NTEXT,
            DisplayType.NUMBER, DisplayType.DECIMAL,
            DisplayType.DATE, DisplayType.DATETIME, DisplayType.TIME,
            DisplayType.BOOL, DisplayType.EMAIL, DisplayType.URL, DisplayType.PHONE,
            DisplayType.LOCATION, DisplayType.TAG, DisplayType.SERIES,
            DisplayType.IMAGE, DisplayType.FILE,
            DisplayType.PICKLIST, DisplayType.MULTISELECT, DisplayType.CLASSIFICATION,
            DisplayType.REFERENCE, DisplayType.N2NREFERENCE);

    // 流水号重置周期（对应 SeriesZeroResetJob）
    private static final Set<String> SERIES_ZEROS = new HashSet<>(Arrays.asList("D", "W", "M", "Y"));

    // 自引用标记（引用字段所在实体自身）
    private static final String SELF_REF = "@self";

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String entityIdent = args.getString("entity");
        if (StringUtils.isBlank(entityIdent)) {
            throw new KnownToolException("实体 (entity) 不能为空");
        }
        Entity entity = ToolHelper.resolveEntity(entityIdent);
        if (entity == null) {
            throw new KnownToolException("未知实体 : " + entityIdent + ToolHelper.suggestEntity(entityIdent));
        }

        String fieldLabel = args.getString("fieldLabel");
        if (StringUtils.isBlank(fieldLabel)) {
            throw new KnownToolException("字段名称 (fieldLabel) 不能为空");
        }

        String fieldName = StringUtils.trimToNull(args.getString("fieldName"));

        DisplayType dt = parseDisplayType(args.getString("type"));

        String refEntity = null;
        JSON extConfig = null;
        JSONArray options = null;
        String classificationName = null;
        String seriesFormat = null;
        String seriesZero = null;

        if (dt == DisplayType.REFERENCE || dt == DisplayType.N2NREFERENCE) {
            refEntity = resolveRefEntity(args.getString("refEntity"), entity);

        } else if (dt == DisplayType.PICKLIST || dt == DisplayType.MULTISELECT) {
            options = args.getJSONArray("options");
            if (options == null || options.isEmpty()) {
                throw new KnownToolException("下拉列表/多选字段必须指定选项 (options)，如 [\"选项1\", \"选项2\"]");
            }

        } else if (dt == DisplayType.CLASSIFICATION) {
            ID dataId = resolveClassification(args.getString("classification"));
            extConfig = JSONUtils.toJSONObject(EasyFieldConfigProps.CLASSIFICATION_USE, dataId);
            classificationName = getClassificationName(dataId);

        } else if (dt == DisplayType.SERIES) {
            seriesFormat = StringUtils.trimToNull(args.getString("seriesFormat"));
            seriesZero = StringUtils.trimToNull(args.getString("seriesZero"));
            if (seriesZero != null && !SERIES_ZEROS.contains(seriesZero)) {
                throw new KnownToolException("无效的流水号重置周期 (seriesZero) : " + seriesZero
                        + "，可用值: D(每天), W(每周), M(每月), Y(每年)");
            }
            JSONObject ext = new JSONObject(true);
            if (seriesFormat != null) ext.put(EasyFieldConfigProps.SERIES_FORMAT, seriesFormat);
            if (seriesZero != null) ext.put(EasyFieldConfigProps.SERIES_ZERO, seriesZero);
            if (!ext.isEmpty()) extConfig = ext;
        }

        // 实体结构是系统核心，未确认时仅返回改动清单，须用户二次确认后才创建
        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = buildChanges(entity, fieldLabel, fieldName, dt, refEntity,
                    options, classificationName, seriesFormat, seriesZero, args.getString("comments"));
            return JSONUtils.toJSONObject(
                    new String[]{"status", "needConfirm", "changes", "message"},
                    new Object[]{"ok", true, changes,
                            "本次操作尚未执行。新建字段会变更实体结构，请先将改动清单完整转述给用户并征求确认，"
                                    + "用户明确同意后再以相同参数并设置 confirmed=true 重新调用本工具执行创建。"
                                    + "用户未确认或要求调整时不得执行创建"});
        }

        fieldName = new Field2Schema(UserContextHolder.getUser()).createField(
                entity, fieldLabel, fieldName, dt, args.getString("comments"), refEntity, extConfig);

        // 下拉列表/多选：字段创建后补充选项
        if (dt == DisplayType.PICKLIST || dt == DisplayType.MULTISELECT) {
            Field newField = MetadataHelper.getEntity(entity.getEntityCode()).getField(fieldName);
            createPickListItems(newField, options);
        }

        String fieldsUrl = AppUtils.getContextPath("/admin/entity/" + entity.getName() + "/fields");
        return JSONUtils.toJSONObject(
                new String[]{"status", "entity", "field", "label", "type", "url", "message"},
                new Object[]{"ok", entity.getName(), fieldName, fieldLabel, dt.name(), fieldsUrl,
                        String.format("已成功在实体 [%s] 中创建字段 [%s](%s)，[点击查看实体字段列表](%s)，请将此链接展示给用户，以便其核对字段类型与配置是否符合预期",
                                EasyMetaFactory.getLabel(entity), fieldLabel, fieldName, fieldsUrl)});
    }

    /**
     * 解析引用实体。支持 @self 引用字段所在实体自身
     *
     * @param refIdent
     * @param entity
     * @return
     */
    private static String resolveRefEntity(String refIdent, Entity entity) {
        String ref = StringUtils.trimToNull(refIdent);
        if (ref == null) {
            throw new KnownToolException("引用字段必须指定引用实体 (refEntity)");
        }

        if (SELF_REF.equals(ref) || ref.equalsIgnoreCase(entity.getName())) {
            return entity.getName();
        }

        Entity refMeta;
        try {
            refMeta = ToolHelper.resolveEntity(ref);
        } catch (KnownToolException ex) {
            // 标签重名时不猜测意图，提示改用 @self 显式表示自引用
            if (ref.equalsIgnoreCase(EasyMetaFactory.getLabel(entity))) {
                throw new KnownToolException(CommonsUtils.getRootMessage(ex)
                        + "。若确为引用本实体自身，请将 refEntity 改为 " + SELF_REF);
            }
            throw ex;
        }
        if (refMeta == null) {
            throw new KnownToolException("无效引用实体 : " + ref + ToolHelper.suggestEntity(ref));
        }
        return refMeta.getName();
    }

    /**
     * 解析字段类型
     *
     * @param typeStr
     * @return
     */
    private DisplayType parseDisplayType(String typeStr) {
        if (StringUtils.isBlank(typeStr)) {
            throw new KnownToolException("字段类型 (type) 不能为空，可用类型: " + buildAllowedTypesDesc());
        }

        DisplayType dt;
        try {
            dt = DisplayType.valueOf(typeStr.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new KnownToolException("无效字段类型 : " + typeStr + "，可用类型: " + buildAllowedTypesDesc());
        }

        if (!ALLOWED_TYPES.contains(dt)) {
            if (dt == DisplayType.BARCODE) {
                throw new KnownToolException("不支持创建条形码字段 (BARCODE)，此类字段需由用户到实体的字段页手动添加，"
                        + "请引导用户操作而不要重复尝试；若只需承载码值内容，可改用 TEXT 或 SERIES 字段");
            }
            throw new KnownToolException("不支持创建该字段类型 : " + typeStr + "，可用类型: " + buildAllowedTypesDesc());
        }
        return dt;
    }

    /**
     * 可用类型描述，如 TEXT(文本)
     *
     * @return
     */
    private String buildAllowedTypesDesc() {
        List<String> list = new ArrayList<>();
        for (DisplayType dt : ALLOWED_TYPES) {
            list.add(dt.name() + "(" + dt.getDisplayName() + ")");
        }
        return StringUtils.join(list, ", ");
    }

    /**
     * 构建改动清单（供用户确认）
     *
     * @param entity
     * @param fieldLabel
     * @param fieldName
     * @param dt
     * @param refEntity
     * @param options
     * @param classificationName
     * @param seriesFormat
     * @param seriesZero
     * @param comments
     * @return
     */
    private JSONObject buildChanges(Entity entity, String fieldLabel, String fieldName, DisplayType dt, String refEntity,
                                    JSONArray options, String classificationName, String seriesFormat,
                                    String seriesZero, String comments) {
        JSONObject changes = new JSONObject(true);
        changes.put("操作", "新建字段");
        changes.put("所属实体", EasyMetaFactory.getLabel(entity));
        changes.put("字段名称", fieldLabel);
        if (fieldName != null) changes.put("字段标识", fieldName);
        changes.put("字段类型", dt.getDisplayName());
        if (refEntity != null) {
            changes.put("引用实体", EasyMetaFactory.getLabel(MetadataHelper.getEntity(refEntity)));
        } else if (options != null) {
            List<String> texts = new ArrayList<>();
            for (Object o : options) {
                String text = o instanceof JSONObject ? ((JSONObject) o).getString("text") : String.valueOf(o);
                if (StringUtils.isNotBlank(text)) texts.add(text.trim());
            }
            changes.put("选项", StringUtils.join(texts, "、") + "（第一个为默认值）");
        } else if (classificationName != null) {
            changes.put("分类数据", classificationName);
        }
        if (dt == DisplayType.SERIES) {
            // 未指定编号规则时展示实际生效的默认值，避免用户误认为未配置
            changes.put("编号规则", StringUtils.defaultIfBlank(seriesFormat, DisplayType.SERIES.getDefaultFormat())
                    + (StringUtils.isBlank(seriesFormat) ? "（系统默认）" : ""));
            if (StringUtils.isNotBlank(seriesZero)) changes.put("流水号重置周期", seriesZero);
        }
        if (StringUtils.isNotBlank(comments)) changes.put("描述", comments);

        // 提示同名字段，避免用户误操作
        for (Field f : entity.getFields()) {
            if (fieldLabel.equalsIgnoreCase(EasyMetaFactory.getLabel(f))) {
                changes.put("注意", "该实体已存在同名字段「" + EasyMetaFactory.getLabel(f) + "」，请确认是否需要新建");
                break;
            }
        }
        return changes;
    }

    /**
     * 获取分类数据名称
     *
     * @param dataId
     * @return
     */
    private String getClassificationName(ID dataId) {
        Object[] row = Application.createQueryNoFilter(
                "select name from Classification where dataId = ?").setParameter(1, dataId).unique();
        return row != null && row[0] != null ? (String) row[0] : dataId.toLiteral();
    }

    /**
     * 解析分类数据（支持 ID、名称）
     *
     * @param ident
     * @return
     */
    private ID resolveClassification(String ident) {
        if (StringUtils.isBlank(ident)) {
            throw new KnownToolException("分类字段必须指定分类数据 (classification)");
        }

        Object[][] array = Application.createQueryNoFilter(
                "select dataId,name from Classification where isDisabled = 'F'").array();

        List<Object[]> fuzzy = new ArrayList<>();
        for (Object[] row : array) {
            ID dataId = (ID) row[0];
            String name = (String) row[1];
            if (dataId.toLiteral().equals(ident) || name.equals(ident)) {
                return dataId;
            }
            if (StringUtils.containsIgnoreCase(name, ident) || StringUtils.containsIgnoreCase(ident, name)) {
                fuzzy.add(row);
            }
        }

        if (fuzzy.size() == 1) return (ID) fuzzy.get(0)[0];

        List<String> names = new ArrayList<>();
        for (Object[] row : fuzzy) names.add((String) row[1]);
        String suggest = names.isEmpty() ? "" : "，可用分类: " + StringUtils.join(names, ", ");
        throw new KnownToolException("未找到匹配的分类数据 : " + ident + suggest);
    }

    /**
     * 创建下拉列表/多选选项（默认第一个为默认值）
     *
     * @param field
     * @param options
     */
    private void createPickListItems(Field field, JSONArray options) {
        JSONArray showItems = new JSONArray();
        for (Object o : options) {
            String text = o instanceof JSONObject
                    ? ((JSONObject) o).getString("text") : String.valueOf(o);
            if (StringUtils.isBlank(text)) continue;

            JSONObject item = new JSONObject(true);
            item.put("text", text.trim());
            item.put("default", showItems.isEmpty());
            // 对象格式可指定颜色，透传给 PickListService
            if (o instanceof JSONObject && StringUtils.isNotBlank(((JSONObject) o).getString("color"))) {
                item.put("color", ((JSONObject) o).getString("color"));
            }
            showItems.add(item);
        }

        if (showItems.isEmpty()) {
            throw new KnownToolException("下拉列表/多选字段必须指定有效选项 (options)");
        }

        JSONObject config = new JSONObject(true);
        config.put("show", showItems);
        Application.getBean(PickListService.class).updateBatch(field, config);
    }
}
