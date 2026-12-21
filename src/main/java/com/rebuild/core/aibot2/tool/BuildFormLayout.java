/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.dialect.FieldType;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.JsonSchemaValidator;
import com.rebuild.core.configuration.general.BaseLayoutManager;
import com.rebuild.core.configuration.general.LayoutConfigService;
import com.rebuild.core.configuration.general.ShareToManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.AdminGuard;
import com.rebuild.core.privileges.UserService;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.List;

/**
 * @author devezhao
 * @since 2026/8/27
 */
@Slf4j
public class BuildFormLayout implements Tool, AdminGuard {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    // 表单特殊元素
    private static final String FORM_DIVIDER = "$DIVIDER$";
    private static final String FORM_REFFORM = "$REFFORM$";

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        // 实体
        String entityIdent = args.getString("entity");
        if (StringUtils.isBlank(entityIdent)) {
            throw new KnownToolException("实体 (entity) 不能为空");
        }
        Entity entity = ToolHelper.resolveEntity(entityIdent);
        if (entity == null) {
            throw new KnownToolException("未知实体 : " + entityIdent + ToolHelper.suggestEntity(entityIdent));
        }

        // 布局数据
        JSONArray config = args.getJSONArray("config");
        if (config == null || config.isEmpty()) {
            throw new KnownToolException("布局数据 (config) 不能为空，请先用 GetConfigSchema(schema=form-layout) 获取其结构定义");
        }

        // 字段校验（同时将标签转换为真实字段名）
        validateFormElements(entity, config);

        // Schema 兜底校验
        List<String> schemaErrors = JsonSchemaValidator.validateErrors(JsonSchemaValidator.FORM_LAYOUT, config);
        if (schemaErrors != null && !schemaErrors.isEmpty()) {
            throw new KnownToolException("布局数据不符合规范 : " + ToolHelper.joinErrors(schemaErrors)
                    + "。请修正后重试，可用 GetConfigSchema(schema=form-layout) 查看完整定义");
        }

        String name = StringUtils.trimToNull(args.getString("name"));

        Object[][] sameName = null;
        if (name != null) {
            sameName = Application.createQueryNoFilter(
                            "select configId from LayoutConfig where belongEntity = ? and applyType = ? and configName = ?")
                    .setParameter(1, entity.getName())
                    .setParameter(2, BaseLayoutManager.TYPE_FORM)
                    .setParameter(3, name)
                    .array();
        }

        boolean shareSelf = ShareToManager.SHARE_SELF.equalsIgnoreCase(args.getString("shareTo"));
        String shareTo = shareSelf ? ShareToManager.SHARE_SELF : ShareToManager.SHARE_ALL;
        ID editor = shareSelf ? UserContextHolder.getUser() : UserService.AIBOT_USER;

        // 二次确认
        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("操作", "新建表单布局");
            changes.put("所属实体", EasyMetaFactory.getLabel(entity));
            if (name != null) changes.put("布局名称", name);
            if (sameName != null && sameName.length > 0) changes.put("注意", "该实体已存在同名表单布局，新建后将共存，请确认是否需要");
            changes.put("共享范围", shareSelf ? "仅创建人可见" : "全部用户");
            changes.put("布局项数", config.size() + " 项");
            changes.put("布局数据", config);
            return JSONUtils.toJSONObject(
                    new String[]{"status", "needConfirm", "changes", "message"},
                    new Object[]{"ok", true, changes,
                            "本次操作尚未执行。请先将改动清单完整转述给用户并征求确认，"
                                    + "用户明确同意后再以相同参数并设置 confirmed=true 重新调用本工具执行创建。"
                                    + "用户未确认或要求调整时不得执行创建"});
        }

        // 落库
        Record record = EntityHelper.forNew(EntityHelper.LayoutConfig, editor);
        record.setString("belongEntity", entity.getName());
        record.setString("applyType", BaseLayoutManager.TYPE_FORM);
        record.setString("config", config.toJSONString());
        record.setString("shareTo", shareTo);
        if (name != null) record.setString("configName", name);
        record = Application.getBean(LayoutConfigService.class).create(record);
        ID configId = record.getPrimary();

        log.info("Layout(FORM) created via AI : {} on {}", configId, entity.getName());

        // 该实体现有表单布局数（含本次新建）
        Object[] cnt = Application.createQueryNoFilter(
                        "select count(configId) from LayoutConfig where belongEntity = ? and applyType = ?")
                .setParameter(1, entity.getName())
                .setParameter(2, BaseLayoutManager.TYPE_FORM)
                .unique();
        int layoutCount = cnt == null ? 1 : ((Number) cnt[0]).intValue();

        String url = AppUtils.getContextPath("/admin/entity/" + entity.getName() + "/form-design?id=" + configId);
        String message = String.format("已成功创建表单布局 [%s]（%s）。该实体目前共有 %d 个表单布局，[点击进入表单设计器](%s) 查看、切换或启用不同布局，请将此链接展示给用户，以便其核对字段排布是否符合预期",
                StringUtils.defaultIfBlank(name, "未命名"), EasyMetaFactory.getLabel(entity), layoutCount, url);

        return JSONUtils.toJSONObject(
                new String[]{"status", "id", "entity", "name", "url", "message"},
                new Object[]{"ok", configId.toLiteral(), entity.getName(), name, url, message});
    }

    /**
     * 校验表单布局元素，字段标签转换为真实字段名
     *
     * @param entity
     * @param elements
     */
    private void validateFormElements(Entity entity, JSONArray elements) {
        for (int i = 0; i < elements.size(); i++) {
            String at = "config[" + (i + 1) + "] ";
            JSONObject el = elements.getJSONObject(i);
            if (el == null) throw new KnownToolException(at + "必须是对象");

            String field = el.getString("field");
            if (StringUtils.isBlank(field)) throw new KnownToolException(at + "缺少 field（字段名）");

            // 分割线
            if (FORM_DIVIDER.equals(field)) continue;

            // 引用表单
            if (FORM_REFFORM.equals(field)) {
                String reffield = el.getString("reffield");
                if (StringUtils.isBlank(reffield)) {
                    throw new KnownToolException(at + "$REFFORM$（引用表单）必须指定 reffield（关联字段名）");
                }
                Field rf = ToolHelper.resolveField(entity, reffield);
                if (rf.getType() != FieldType.REFERENCE) {
                    throw new KnownToolException(at + "reffield 必须是引用字段 : " + rf.getName());
                }
                el.put("reffield", rf.getName());
                continue;
            }

            el.put("field", ToolHelper.resolveField(entity, field).getName());
        }
    }
}
