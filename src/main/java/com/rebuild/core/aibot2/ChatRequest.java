/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.vector.FileData;
import com.rebuild.core.aibot2.vector.ListData;
import com.rebuild.core.aibot2.vector.RecordData;
import com.rebuild.core.aibot2.vector.RefChatData;
import com.rebuild.core.aibot2.vector.VectorData;
import com.rebuild.core.aibot2.vector.VectorDataChunk;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.general.BatchOperatorQuery;
import com.rebuild.core.support.general.RecordBuilder;
import com.rebuild.utils.JSONUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import javax.servlet.http.HttpServletRequest;

/**
 * 单次会话请求
 *
 * @author Zixin
 * @since 2025/11/1
 */
@Slf4j
public class ChatRequest {

    @Getter
    private final ID chatid;
    @Getter
    private final JSONObject reqJson;

    private static final int MAX_ATTACH_ITEMS = 10;
    private static final int MAX_ATTACH_LIST_ROWS = 200;
    private static final int MAX_VECTOR_CHARS = 50000;

    private String vectorDataContent;

    public ChatRequest(HttpServletRequest request, ID chatid) {
        this((JSONObject) ServletUtils.getRequestJson(request), chatid);
    }

    public ChatRequest(JSONObject requestJson, ID chatid) {
        this.chatid = chatid;
        this.reqJson = requestJson;
    }

    /**
     * 获取请求中指定的技能名称（支持逗号分隔多个）
     */
    public String getSkill() {
        return reqJson.getString("skill");
    }

    /**
     * 是否为计划模式（AI 先输出方案，用户确认后再执行）
     */
    public boolean getPlanMode() {
        return reqJson.getBooleanValue("planMode");
    }

    /**
     * 是否为计划确认后执行（用户已在计划模式中确认方案，写操作工具可直接执行）
     */
    public boolean getPlanConfirmed() {
        return reqJson.getBooleanValue("planConfirmed");
    }

    /**
     * 获取用户消息内容（含附加数据注入），仅用于当前会话请求，不用于历史消息恢复
     */
    public String getUserContent() {
        return getUserContent(true, true);
    }

    /**
     * 获取用户消息内容
     *
     * @param withVector
     * @return
     */
    public String getUserContent(boolean withVector) {
        return getUserContent(withVector, false);
    }

    /**
     * 获取用户消息内容
     *
     * @param withVector     是否注入引用的附加数据
     * @param persistAttach 是否将解析结果缓存到 AibotChatAttach（仅当前请求需要）
     * @return
     */
    public String getUserContent(boolean withVector, boolean persistAttach) {
        String c = reqJson.getString("content");
        if (!withVector) return c;

        String vdc = getVectorDataContent(persistAttach);
        if (vdc == null) return c;
        return vdc + VectorData.NN + c;
    }

    /**
     * @return
     */
    protected String getVectorDataContent() {
        return getVectorDataContent(true);
    }

    /**
     * @param persistAttach
     * @return
     */
    protected String getVectorDataContent(boolean persistAttach) {
        if (vectorDataContent != null) return vectorDataContent;

        JSONArray attach = (JSONArray) reqJson.get("attach");
        if (CollectionUtils.isEmpty(attach)) return null;
        if (attach.size() > MAX_ATTACH_ITEMS) {
            throw new AiBotException("一次最多引用 " + MAX_ATTACH_ITEMS + " 项内容");
        }

        ID user = UserContextHolder.getUser(true);
        if (user == null) {
            // 内部/后台调用不新建引用内容，仅允许复用已缓存的解析结果
            Object[] cached = queryCachedAttach(attach.toJSONString());
            if (cached == null) return null;
            vectorDataContent = (String) cached[0];
            return vectorDataContent;
        }

        // 先校验再读缓存，避免权限收回后仍能复用旧结果
        validateAttach(attach, user);

        String attachKey = attach.toJSONString();
        Object[] e = queryCachedAttach(attachKey);
        if (e != null) {
            vectorDataContent = (String) e[0];
            return vectorDataContent;
        }

        VectorDataChunk vdc = new VectorDataChunk();
        for (int i = 0; i < attach.size(); i++) {
            JSONObject item = attach.getJSONObject(i);
            if (item == null) continue;

            String record = item.getString("record");
            String orListFilter = item.getString("listFilter");
            String orFile = item.getString("file");
            String refChat = item.getString("refChat");
            if (ID.isId(record)) {
                vdc.addVectorData(new RecordData(ID.valueOf(record)));
            } else if (JSONUtils.wellFormat(orListFilter)) {
                vdc.addVectorData(new ListData(JSONObject.parseObject(orListFilter)));
            } else if (StringUtils.isNotBlank(orFile)) {
                vdc.addVectorData(new FileData(orFile));
            } else if (ID.isId(refChat)) {
                vdc.addVectorData(new RefChatData(ID.valueOf(refChat)));
            }
        }

        String vector = StringUtils.trim(vdc.toVector());
        if (StringUtils.isEmpty(vector)) return null;
        if (vector.length() > MAX_VECTOR_CHARS) {
            vector = vector.substring(0, MAX_VECTOR_CHARS) + "\n\n...（引用内容过长，已截断）";
        }
        vectorDataContent = vector;

        if (persistAttach) {
            RecordBuilder.builder(EntityHelper.AibotChatAttach)
                    .add("chatId", chatid)
                    .add("content", attachKey)
                    .add("vectorData", vectorDataContent)
                    .save(UserService.SYSTEM_USER);
        }

        return vectorDataContent;
    }

    private Object[] queryCachedAttach(String attachKey) {
        return Application.createQueryNoFilter(
                "select vectorData from AibotChatAttach where chatId = ? and content = ?")
                .setParameter(1, chatid)
                .setParameter(2, attachKey)
                .unique();
    }

    /**
     * 校验引用的记录与会话均属于当前用户可访问范围
     *
     * @param attach
     * @param user
     */
    private static void validateAttach(JSONArray attach, ID user) {
        for (int i = 0; i < attach.size(); i++) {
            JSONObject item = attach.getJSONObject(i);
            if (item == null) continue;

            String record = item.getString("record");
            String orListFilter = item.getString("listFilter");
            String refChat = item.getString("refChat");
            if (ID.isId(record)) {
                validateAttachRecord(ID.valueOf(record), user);
            } else if (JSONUtils.wellFormat(orListFilter)) {
                validateAttachList(item, JSONObject.parseObject(orListFilter), user);
            } else if (ID.isId(refChat)) {
                validateAttachChat(ID.valueOf(refChat), user);
            }
        }
    }

    private static void validateAttachRecord(ID recordId, ID user) {
        if (!MetadataHelper.containsEntity(recordId.getEntityCode())) {
            throw new AiBotException("引用的记录不存在");
        }
        Entity entity = MetadataHelper.getEntity(recordId.getEntityCode());
        if (!MetadataHelper.isBusinessEntity(entity)) {
            throw new AiBotException("不支持引用该类型记录");
        }
        if (!Application.getPrivilegesManager().allowRead(user, recordId)) {
            throw new AiBotException("无权访问引用的记录");
        }
    }

    private static void validateAttachChat(ID chatId, ID user) {
        if (chatId.getEntityCode() != EntityHelper.AibotChat) {
            throw new AiBotException("引用的会话不存在");
        }
        Object createdBy = QueryHelper.queryFieldValue(chatId, "createdBy");
        if (createdBy == null) {
            throw new AiBotException("引用的会话不存在");
        }
        if (!user.equals(createdBy) && !UserHelper.isAdmin(user)) {
            throw new AiBotException("无权引用该会话");
        }
    }

    private static void validateAttachList(JSONObject item, JSONObject listFilter, ID user) {
        String entityName = listFilter.getString("entity");
        if (StringUtils.isBlank(entityName) || !MetadataHelper.containsEntity(entityName)) {
            throw new AiBotException("引用的记录列表无效");
        }
        Entity entity = MetadataHelper.getEntity(entityName);
        if (!MetadataHelper.isBusinessEntity(entity)) {
            throw new AiBotException("不支持引用该类型记录列表");
        }
        if (!Application.getPrivilegesManager().allowRead(user, entity.getEntityCode())) {
            throw new AiBotException("无权访问引用的记录列表");
        }

        // 忽略客户端“选中记录”，统一按查询条件走权限过滤，避免 DR_SELECTED 绕过
        listFilter.put("_dataRange", BatchOperatorQuery.DR_PAGED);
        listFilter.put("pageNo", 1);
        int pageSize = listFilter.getIntValue("pageSize");
        if (pageSize <= 0 || pageSize > MAX_ATTACH_LIST_ROWS) {
            listFilter.put("pageSize", MAX_ATTACH_LIST_ROWS);
        }
        item.put("listFilter", listFilter.toJSONString());
    }
}
