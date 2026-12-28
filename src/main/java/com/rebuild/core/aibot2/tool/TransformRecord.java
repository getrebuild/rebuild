/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.general.TransformManager;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.service.general.transform.RecordTransfomer43;
import com.rebuild.core.support.general.FieldValueHelper;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * @author RB
 * @since 2026/12/28
 */
@Slf4j
public class TransformRecord implements Tool {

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

        ID recordId = ToolHelper.resolveId(args.getString("recordId"), "recordId");
        String transform = StringUtils.trimToNull(args.getString("transform"));
        if (transform == null) {
            throw new KnownToolException("记录转换配置 (transform) 不能为空，传配置名称或配置 ID");
        }
        ID targetRecordId = StringUtils.isBlank(args.getString("targetRecordId"))
                ? null : ToolHelper.resolveId(args.getString("targetRecordId"), "targetRecordId");
        boolean updateTarget = targetRecordId != null;

        ID user = UserContextHolder.getUser();
        if (user == null) {
            throw new KnownToolException("此操作仅限登录用户使用");
        }
        if (!MetadataHelper.containsEntity(recordId.getEntityCode())
                || !Application.getPrivilegesManager().allowRead(user, recordId)) {
            throw new KnownToolException("记录不存在或无权访问 : " + recordId);
        }

        Entity sourceEntity = MetadataHelper.getEntity(recordId.getEntityCode());
        ConfigBean config = resolveTransform(sourceEntity, transform);
        String configName = config.getString("name");

        Entity targetEntity = MetadataHelper.getEntity(config.getString("target"));
        if (updateTarget) {
            if (!MetadataHelper.containsEntity(targetRecordId.getEntityCode())) {
                throw new KnownToolException("目标记录不存在 : " + targetRecordId);
            }
            ToolHelper.checkRecordEntity(targetRecordId, targetEntity);
            if (!Application.getPrivilegesManager().allowRead(user, targetRecordId)
                    || !Application.getPrivilegesManager().allowUpdate(user, targetEntity.getEntityCode())) {
                throw new KnownToolException("目标记录不存在或无权更新 : " + targetRecordId);
            }
        } else {
            if (targetEntity.getMainEntity() != null) {
                throw new KnownToolException("转换配置「" + configName
                        + "」的目标是明细实体，需传入已存在的目标记录 targetRecordId，暂不支持新建明细记录");
            }
            if (!Application.getPrivilegesManager().allowCreate(user, targetEntity.getEntityCode())) {
                throw new KnownToolException("无权创建 [" + EasyMetaFactory.getLabel(targetEntity) + "] 记录");
            }
        }

        JSONObject transConfig = (JSONObject) config.getJSON("config");
        if (transConfig == null || MapUtils.isEmpty(transConfig.getJSONObject("fieldsMapping"))) {
            throw new KnownToolException("转换配置「" + configName + "」未设置字段映射");
        }

        RecordTransfomer43 transfomer = RecordTransfomer43.create(config.getID("id"));
        if (!transfomer.checkFilter(recordId)) {
            throw new KnownToolException("当前记录不符合转换配置「" + configName + "」的转换条件");
        }

        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("操作", updateTarget ? "记录转换（更新已有目标记录）" : "记录转换（新建目标记录）");
            changes.put("源记录", FieldValueHelper.getLabelNotry(recordId));
            changes.put("转换配置", configName);
            changes.put("目标实体", EasyMetaFactory.getLabel(targetEntity));
            if (updateTarget) changes.put("目标记录", FieldValueHelper.getLabelNotry(targetRecordId));
            return ConfirmSupport.pendingResult(changes);
        }

        ID newId;
        try {
            newId = transfomer.transform(recordId, null, targetRecordId);
        } catch (Exception ex) {
            throw new KnownToolException("记录转换失败 : " + CommonsUtils.getRootMessage(ex), ex);
        }
        if (newId == null) {
            throw new KnownToolException("记录转换失败 : 未生成目标记录");
        }

        List<ID> newIds = new ArrayList<>();
        ID[] theNewIds = transfomer.getTheNewIds();
        if (theNewIds != null) {
            for (ID id : theNewIds) {
                if (id != null) newIds.add(id);
            }
        }
        if (newIds.isEmpty()) newIds.add(newId);
        for (ID id : newIds) AibotContextHolder.addToolAffected(id);

        String url = AppUtils.getContextPath("/app/redirect?id=" + newId + "&type=newtab");
        String message = updateTarget
                ? String.format("已通过「%s」更新目标 %s 记录，[点击查看记录](%s)，请将此链接展示给用户核对",
                configName, EasyMetaFactory.getLabel(targetEntity), url)
                : String.format("已通过「%s」转换为 %s 记录 %s 条，[点击查看记录](%s)，请将此链接展示给用户核对",
                configName, EasyMetaFactory.getLabel(targetEntity), newIds.size(), url);

        JSONObject result = new JSONObject(true);
        result.put("status", "ok");
        result.put("id", newId.toLiteral());
        result.put("action", updateTarget ? "updated" : "created");
        JSONArray idArray = new JSONArray();
        for (ID id : newIds) idArray.add(id.toLiteral());
        result.put("newIds", idArray);
        result.put("entity", targetEntity.getName());
        result.put("entityLabel", EasyMetaFactory.getLabel(targetEntity));
        result.put("url", url);
        result.put("message", message);
        return result;
    }

    /**
     * 解析转换配置：支持配置 ID 或名称，配置须属于源记录所在实体且未停用
     *
     * @param sourceEntity
     * @param transform
     * @return
     */
    private ConfigBean resolveTransform(Entity sourceEntity, String transform) {
        List<ConfigBean> configs = TransformManager.instance.getRawTransforms(sourceEntity.getName());

        ConfigBean found = null;
        if (ID.isId(transform)) {
            ID configId = ID.valueOf(transform);
            for (ConfigBean cb : configs) {
                if (configId.equals(cb.getID("id"))) {
                    found = cb;
                    break;
                }
            }
            if (found == null) {
                throw new KnownToolException("记录转换配置不存在或不属于 ["
                        + EasyMetaFactory.getLabel(sourceEntity) + "] : " + transform);
            }
        } else {
            List<ConfigBean> matched = new ArrayList<>();
            for (ConfigBean cb : configs) {
                if (transform.equalsIgnoreCase(StringUtils.trimToEmpty(cb.getString("name")))) {
                    matched.add(cb);
                }
            }
            if (matched.isEmpty()) {
                throw new KnownToolException("未找到记录转换配置「" + transform + "」，["
                        + EasyMetaFactory.getLabel(sourceEntity) + "] 可用的转换配置 : " + availableNames(configs));
            }
            if (matched.size() > 1) {
                StringBuilder ids = new StringBuilder();
                for (ConfigBean cb : matched) {
                    if (ids.length() > 0) ids.append("、");
                    ids.append(cb.getID("id"));
                }
                throw new KnownToolException("存在多个同名记录转换配置「" + transform + "」，请改用配置 ID : " + ids);
            }
            found = matched.get(0);
        }

        if (Boolean.TRUE.equals(found.getBoolean("disabled"))) {
            throw new KnownToolException("记录转换配置已停用 : " + found.getString("name"));
        }
        return found;
    }

    private String availableNames(List<ConfigBean> configs) {
        StringBuilder names = new StringBuilder();
        for (ConfigBean cb : configs) {
            if (Boolean.TRUE.equals(cb.getBoolean("disabled"))) continue;
            if (names.length() > 0) names.append("、");
            names.append(cb.getString("name"));
        }
        return names.length() == 0 ? "无" : names.toString();
    }
}
