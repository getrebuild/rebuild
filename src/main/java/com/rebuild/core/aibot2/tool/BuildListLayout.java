/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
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
public class BuildListLayout implements Tool, AdminGuard {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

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
            throw new KnownToolException("布局数据 (config) 不能为空，请先用 GetConfigSchema(schema=list-layout) 获取其结构定义");
        }

        // 字段校验（同时将标签转换为真实字段名）
        validateListColumns(entity, config);

        // Schema 兜底校验
        List<String> schemaErrors = JsonSchemaValidator.validateErrors(JsonSchemaValidator.LIST_LAYOUT, config);
        if (schemaErrors != null && !schemaErrors.isEmpty()) {
            throw new KnownToolException("布局数据不符合规范 : " + ToolHelper.joinErrors(schemaErrors)
                    + "。请修正后重试，可用 GetConfigSchema(schema=list-layout) 查看完整定义");
        }

        String name = StringUtils.trimToNull(args.getString("name"));

        Object[][] sameName = null;
        if (name != null) {
            sameName = Application.createQueryNoFilter(
                            "select configId from LayoutConfig where belongEntity = ? and applyType = ? and configName = ?")
                    .setParameter(1, entity.getName())
                    .setParameter(2, BaseLayoutManager.TYPE_DATALIST)
                    .setParameter(3, name)
                    .array();
        }

        // 列表布局固定共享给全部用户
        ID editor = UserService.AIBOT_USER;

        // 二次确认
        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("操作", "新建列表布局（共享给全部用户）");
            changes.put("所属实体", EasyMetaFactory.getLabel(entity));
            if (name != null) changes.put("布局名称", name);
            if (sameName != null && sameName.length > 0) changes.put("注意", "该实体已存在同名列表布局，新建后将共存，请确认是否需要");
            changes.put("显示列数", config.size() + " 列");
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
        record.setString("applyType", BaseLayoutManager.TYPE_DATALIST);
        record.setString("config", config.toJSONString());
        record.setString("shareTo", ShareToManager.SHARE_ALL);
        if (name != null) record.setString("configName", name);
        record = Application.getBean(LayoutConfigService.class).create(record);
        ID configId = record.getPrimary();

        log.info("Layout(DATALIST) created via AI : {} on {}", configId, entity.getName());

        // 该实体现有列表布局数（含本次新建）
        Object[] cnt = Application.createQueryNoFilter(
                        "select count(configId) from LayoutConfig where belongEntity = ? and applyType = ?")
                .setParameter(1, entity.getName())
                .setParameter(2, BaseLayoutManager.TYPE_DATALIST)
                .unique();
        int layoutCount = cnt == null ? 1 : ((Number) cnt[0]).intValue();

        String url = AppUtils.getContextPath("/app/" + entity.getName() + "/list");
        String message = String.format("已成功创建列表布局 [%s]（%s）。该实体目前共有 %d 个列表布局，可在 [实体列表页](%s) 的列表设置中选用、切换不同布局；共享给全部用户的布局将作为默认显示列（已自定义列表的用户不受影响），请提醒用户核对显示列是否符合预期",
                StringUtils.defaultIfBlank(name, "未命名"), EasyMetaFactory.getLabel(entity), layoutCount, url);

        return JSONUtils.toJSONObject(
                new String[]{"status", "id", "entity", "name", "url", "message"},
                new Object[]{"ok", configId.toLiteral(), entity.getName(), name, url, message});
    }

    /**
     * 校验列表布局列，字段标签转换为真实字段名（支持引用路径）
     *
     * @param entity
     * @param columns
     */
    private void validateListColumns(Entity entity, JSONArray columns) {
        for (int i = 0; i < columns.size(); i++) {
            String at = "config[" + (i + 1) + "] ";
            JSONObject col = columns.getJSONObject(i);
            if (col == null) throw new KnownToolException(at + "必须是对象");

            String field = col.getString("field");
            if (StringUtils.isBlank(field)) throw new KnownToolException(at + "缺少 field（字段名）");

            col.put("field", ToolHelper.resolveFieldPath(entity, field));
        }
    }
}
