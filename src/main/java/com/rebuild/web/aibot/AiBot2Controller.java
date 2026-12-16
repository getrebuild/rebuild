/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.aibot;

import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.RespBody;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.AgentDefs;
import com.rebuild.core.aibot2.AgentQuota;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.Chat;
import com.rebuild.core.aibot2.ChatLogger;
import com.rebuild.core.aibot2.ChatManager;
import com.rebuild.core.aibot2.ChatRequest;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.Message;
import com.rebuild.core.aibot2.SkillDefs;
import com.rebuild.core.aibot2.StreamEcho;
import com.rebuild.core.aibot2.SuggestQuestions;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.KVStorage;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.web.BaseController;
import com.rebuild.web.InvalidParameterException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * @author devezhao
 * @since 2025/4/12
 */
@Slf4j
@RestController
@RequestMapping("/aibot2")
public class AiBot2Controller extends BaseController {

    @PostMapping("post/chat")
    public void chat(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String unavailable = getUnavailableMsg(req);
        if (unavailable != null) {
            ServletUtils.writeJson(resp, Message.error(unavailable).toJSONString());
            return;
        }

        ChatRequest chatRequest;
        try {
            chatRequest = buildChatRequest(req);
        } catch (InvalidParameterException ex) {
            ServletUtils.writeJson(resp, Message.error(CommonsUtils.getRootMessage(ex)).toJSONString());
            return;
        }
        Chat chat = ChatManager.getChat(chatRequest.getChatid());
        AibotContextHolder.setAgent(chat.getAgent(), false);

        String quotaExceeded = AgentQuota.check(chat.getAgent());
        if (quotaExceeded != null) {
            ServletUtils.writeJson(resp, Message.error(quotaExceeded).toJSONString());
            return;
        }

        if (!chat.tryBeginRun()) {
            ServletUtils.writeJson(resp,
                    Message.error(Language.L("会话正在处理中，请稍后再试")).toJSONString());
            return;
        }

        try {
            Message respMessage = chat.post(chatRequest);
            JSONObject respJson = respMessage.toJSON();
            respJson.remove("toolHistory");
            if (chat.getAgent() != null && chat.getAgent().isHideReasoning()) respJson.remove("reasoning");
            ServletUtils.writeJson(resp, respJson.toJSONString());
        } catch (Throwable ex) {
            log.error("chat-post", ex);
            String errorMsg = Language.L("请求错误") + ":" + CommonsUtils.getRootMessage(ex);
            ServletUtils.writeJson(resp, Message.error(errorMsg).toJSONString());

            // 错误落库
            try {
                chat.completionError(errorMsg, chatRequest);
            } catch (Exception e) {
                log.warn("Failed to save error message for chat", e);
            }
        } finally {
            chat.endRun();
        }
    }

    @PostMapping("post/chat-stream")
    public void chatStream(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String unavailable = getUnavailableMsg(req);
        if (unavailable != null) {
            StreamEcho.error(unavailable, resp.getWriter());
            return;
        }

        ChatRequest chatRequest;
        try {
            chatRequest = buildChatRequest(req);
        } catch (InvalidParameterException ex) {
            StreamEcho.error(CommonsUtils.getRootMessage(ex), resp.getWriter());
            return;
        }
        Chat chat = ChatManager.getChat(chatRequest.getChatid());
        AibotContextHolder.setAgent(chat.getAgent(), false);

        String quotaExceeded = AgentQuota.check(chat.getAgent());
        if (quotaExceeded != null) {
            StreamEcho.error(quotaExceeded, resp.getWriter());
            return;
        }

        if (!chat.tryBeginRun()) {
            StreamEcho.error(Language.L("会话正在处理中，请稍后再试"), resp.getWriter());
            return;
        }

        try {
            chat.stream(chatRequest, resp);
        } catch (Throwable ex) {
            log.error("chat-stream", ex);
            String errorMsg = Language.L("请求错误") + ":" + CommonsUtils.getRootMessage(ex);
            try {
                StreamEcho.error(errorMsg, resp.getWriter());
            } catch (Exception ignored) {
                // writer 可能已关闭
            }

            // 错误落库
            try {
                chat.completionError(errorMsg, chatRequest);
            } catch (Exception e) {
                log.warn("Failed to save error message for chat", e);
            }
        } finally {
            chat.endRun();
        }
    }

    // 默认助手不可用（未配置或已禁用）时，若所使用的智能体具备自有模型连接（含回退系统配置）则放行
    private String getUnavailableMsg(HttpServletRequest req) {
        ID user = getRequestUser(req);
        AibotAgent agent = null;
        boolean useDefault;
        ID chatid = getOwnedChatId(req);
        if (chatid != null) {
            JSONObject viewing = getViewing(chatid, user);
            if (viewing != null) return getViewingHint(viewing);
            Chat chat = ChatManager.getChat(chatid);
            agent = chat.getAgent();
            // 以库中绑定的智能体 ID 判断，避免禁用后回退默认智能体导致拦截失效
            ID agentId = chat.getBoundAgentId();
            useDefault = agentId == null;
            // 会话所用智能体已被禁用、取消共享或删除
            if (!useDefault && !AibotConfigManager.instance.isAgentAvailable(agentId, user)) {
                return Language.L("智能体已禁用，不能继续对话");
            }
        } else {
            ID agentId = getIdParameter(req, "agent");
            useDefault = agentId == null;
            if (agentId != null) {
                if (!AibotConfigManager.instance.isAgentAvailable(agentId, user)) {
                    return Language.L("智能体不存在或已被删除");
                }
                agent = AgentDefs.getAgentQuietly(agentId);
            }
        }

        if (agent != null && StringUtils.isNotBlank(agent.getModelConfigError())) {
            return agent.getModelConfigError();
        }

        if (useDefault) {
            if (Config.defaultAgentAvailable()) return null;
            if (Config.availableAiBot()) {
                // 历史会话无法切换智能体，只能提示不能继续
                if (chatid != null) return Language.L("智能体已禁用，不能继续对话");
                return Language.L("请先选择智能体");
            }
            return UserHelper.isAdmin(user)
                    ? Language.L("请配置 [Rex AI 助手](/admin/integration/aibot) 后使用")
                    : Language.L("请联系管理员配置 Rex AI 助手后使用");
        }

        if (agent != null && agent.usable()) return null;

        return UserHelper.isAdmin(user)
                ? Language.L("请配置 [Rex AI 助手](/admin/integration/aibot) 后使用")
                : Language.L("请联系管理员配置 Rex AI 助手后使用");
    }

    private ChatRequest buildChatRequest(HttpServletRequest req) {
        JSONObject reqJson = (JSONObject) ServletUtils.getRequestJson(req);
        ID user = getRequestUser(req);
        ID chatid = getOwnedChatId(req);
        if (chatid == null) {
            String s = reqJson.getString("content");
            ID agentId = getIdParameter(req, "agent");
            if (agentId != null && !AibotConfigManager.instance.isAgentAvailable(agentId, user)) {
                throw new InvalidParameterException(Language.L("智能体不存在或已被删除"));
            }
            chatid = ChatManager.initChat(user, s, agentId);
        }

        reqJson.put("sendTime", System.currentTimeMillis());
        return new ChatRequest(reqJson, chatid);
    }

    private ID getOwnedChatId(HttpServletRequest req) {
        ID chatid = getIdParameter(req, "chatid");
        if (chatid == null) return null;

        ID user = getRequestUser(req);
        Object[] owner = getChatOwner(chatid);
        Assert.notNull(owner, "Chat Not Found : " + chatid);
        ID createdBy = (ID) owner[0];
        if (UserHelper.isAdmin(user)) return chatid;
        // 系统会话仅管理员可查看
        if (!user.equals(createdBy) || ChatManager.isSystemChat(createdBy, (String) owner[1])) return null;
        return chatid;
    }

    private static Object[] getChatOwner(ID chatid) {
        return Application.createQueryNoFilter("select createdBy,source from AibotChat where chatId = ?")
                .setParameter(1, chatid)
                .unique();
    }

    /**
     * 非本人普通会话（系统会话、管理员查看他人/访客会话）的查看上下文，普通会话返回 null
     */
    private static JSONObject getViewing(ID chatid, ID user) {
        if (!UserHelper.isAdmin(user)) return null;
        Object[] owner = getChatOwner(chatid);
        if (owner == null) return null;
        ID createdBy = (ID) owner[0];
        String source = (String) owner[1];
        String mode = ChatManager.isSystemChat(createdBy, source) ? "system"
                : (!user.equals(createdBy) ? "admin" : null);
        if (mode == null) return null;
        String ownerName = "system".equals(mode) ? Language.L("系统") : ChatManager.getChatOwnerName(createdBy, source);
        return JSONUtils.toJSONObject(
                new String[]{"mode", "owner"},
                new Object[]{mode, ownerName});
    }

    private static String getViewingHint(JSONObject viewing) {
        return Language.L("正在查看 %s 会话，不能继续对话", viewing.getString("owner"));
    }

    private ID getOwnedChatIdNotNull(HttpServletRequest req) {
        ID id = getOwnedChatId(req);
        Assert.notNull(id, Language.L("会话不存在或无权访问"));
        return id;
    }

    @PostMapping("post/chat-stream-stop")
    public RespBody chatStreamStop(HttpServletRequest req) {
        ID chatid = getOwnedChatIdNotNull(req);
        StreamEcho.setInterrupt(chatid);
        return RespBody.ok();
    }

    @GetMapping("post/chat-init")
    public RespBody chatInit(HttpServletRequest req) {
        ID chatid = getOwnedChatId(req);
        ID user = getRequestUser(req);

        JSONArray messages = new JSONArray();
        JSONArray suggestQuestions = null;
        ID agentId = null;
        if (chatid != null) {
            Chat chat = ChatManager.getChat(chatid);
            boolean hideReasoning = chat.getAgent() != null && chat.getAgent().isHideReasoning();
            chat.getMessages().forEach(m -> {
                JSONObject j = m.toJSON();
                j.remove("toolHistory");
                if (hideReasoning) j.remove("reasoning");
                messages.add(j);
            });
            agentId = chat.getAgent().getAgentId();
        }

        // 默认助手可用，或当前为已存在的默认助手会话时，才提供默认项；默认助手无配置界面，功能开关固定开放
        JSONArray agents = new JSONArray();
        if (Config.defaultAgentAvailable() || (chatid != null && agentId == null)) {
            String defaultAgentName = RebuildConfiguration.get(ConfigurationItem.AibotName);
            agents.add(JSONUtils.toJSONObject(
                    new String[]{"id", "name", "allowNewChat", "allowUpload", "allowSkill"},
                    new Object[]{null, defaultAgentName, true, true, true}));
        }
        agents.addAll(AibotConfigManager.instance.listAgentsForUser(user));

        if (chatid == null) {
            ID initAgent = getIdParameter(req, "agent");
            // 默认助手不可用时，新会话默认选中第一个可用智能体
            if (initAgent == null && !Config.defaultAgentAvailable() && !agents.isEmpty()) {
                initAgent = ID.valueOf(agents.getJSONObject(0).getString("id"));
            }
            agentId = initAgent;

            JSONObject publish = initAgent == null ? null
                    : AibotConfigManager.instance.getPublishConfig(initAgent, AibotConfigManager.TYPE_AGENT);

            String welcome = publish == null ? null : publish.getString("welcome");
            if (StringUtils.isBlank(welcome)) welcome = RebuildConfiguration.get(ConfigurationItem.AibotWelcome);
            if (StringUtils.isBlank(welcome)) {
                welcome = user == null ? Language.L("我们要做什么？") : Language.L("%s，我们要做什么？", UserHelper.getName(user));
            }

            JSON welcomeMsg = JSONUtils.toJSONObject(
                    new String[]{"role", "content"},
                    new Object[]{"ai", welcome});
            messages.add(welcomeMsg);

            String suggests = publish == null ? null : publish.getString("suggestQuestions");
            if (StringUtils.isNotBlank(suggests)) {
                suggestQuestions = new JSONArray();
                for (String line : suggests.split("\n")) {
                    String q = line.trim();
                    if (!q.isEmpty()) suggestQuestions.add(q);
                }
                if (suggestQuestions.isEmpty()) suggestQuestions = null;
            }
            if (suggestQuestions == null) {
                try {
                    suggestQuestions = SuggestQuestions.generate(user);
                } catch (Exception ex) {
                    log.warn("SuggestQuestions failed", ex);
                }
            }
        }

        JSONObject data = JSONUtils.toJSONObject(
                new String[]{"_chatid", "messages"}, new Object[]{chatid, messages});
        if (suggestQuestions != null) {
            data.put("suggestQuestions", suggestQuestions);
        }

        // 非本人普通会话（系统会话、管理员查看他人/访客会话）统一返回查看上下文，决定输入框禁用与侧栏不重置
        JSONObject viewing = chatid == null ? null : getViewing(chatid, user);
        if (viewing != null) data.put("viewing", viewing);

        data.put("agents", agents);
        data.put("agentId", agentId);
        data.put("defaultDisabled", !Config.defaultAgentAvailable());
        data.put("skills", SkillDefs.listSkills());
        return RespBody.ok(data);
    }

    @GetMapping("post/suggest-questions")
    public RespBody suggestQuestions(HttpServletRequest req) {
        ID user = getRequestUser(req);
        return RespBody.ok(SuggestQuestions.generateGuide(user));
    }

    @PostMapping("post/chat-delete")
    public RespBody chatDelete(HttpServletRequest req) {
        ChatManager.deleteChat(getOwnedChatIdNotNull(req));
        return RespBody.ok();
    }

    @GetMapping("post/chat-list")
    public RespBody chatList(HttpServletRequest req) {
        ID user = getRequestUser(req);

        StringBuilder sql = new StringBuilder("select chatId,subject,modifiedOn from AibotChat where createdBy = ? and "
                + ChatManager.VISIBLE_WHERE);
        // 仅轮询指定会话（回答中）时使用
        String[] filterChatids = req.getParameterValues("chatid");
        if (filterChatids != null && filterChatids.length > 0) {
            List<String> ids = new ArrayList<>();
            for (String s : filterChatids) {
                if (ID.isId(s)) ids.add("'" + s + "'");
            }
            if (!ids.isEmpty()) sql.append(" and chatId in (").append(StringUtils.join(ids, ",")).append(")");
        }
        sql.append(" order by modifiedOn desc");

        Object[][] chats = Application.createQueryNoFilter(sql.toString())
                .setParameter(1, user)
                .setLimit(2000)  // 最多显示
                .array();

        // 置顶项（按用户维度存于 KV），排在最前并从日期分组中剔除
        Map<ID, Object[]> chatMap = new HashMap<>();
        for (Object[] c : chats) chatMap.put((ID) c[0], c);

        List<Object[]> pinned = new ArrayList<>();
        for (ID id : getUserTopChats(user)) {
            Object[] c = chatMap.remove(id);
            if (c != null) pinned.add(c);
        }

        // 按日期分组：今天 / 近三天 / 最近一周 / 更早
        long todayStart = org.apache.commons.lang3.time.DateUtils
                .truncate(new Date(), Calendar.DAY_OF_MONTH).getTime();
        long threeDayStart = todayStart - 3 * 24 * 60 * 60 * 1000L;
        long weekStart = todayStart - 7 * 24 * 60 * 60 * 1000L;

        List<Object[]> today = new ArrayList<>();
        List<Object[]> recent3d = new ArrayList<>();
        List<Object[]> week = new ArrayList<>();
        List<Object[]> earlier = new ArrayList<>();
        for (Object[] c : chats) {
            if (!chatMap.containsKey(c[0])) continue;  // 已归入置顶
            long t = ((Date) c[2]).getTime();
            if (t >= todayStart) today.add(c);
            else if (t >= threeDayStart) recent3d.add(c);
            else if (t >= weekStart) week.add(c);
            else earlier.add(c);
        }

        JSONArray data = new JSONArray();
        addChatGroup(data, "pinned", pinned);
        addChatGroup(data, "today", today);
        addChatGroup(data, "recent3d", recent3d);
        addChatGroup(data, "week", week);
        addChatGroup(data, "earlier", earlier);
        return RespBody.ok(data);
    }

    @PostMapping("post/chat-pin")
    public RespBody chatPin(HttpServletRequest req) {
        ID chatid = getOwnedChatIdNotNull(req);
        ID user = getRequestUser(req);

        LinkedList<ID> ids = getUserTopChats(user);
        if (ids.contains(chatid)) {
            ids.remove(chatid);
        } else {
            if (ids.size() >= 9) ids.removeLast();
            ids.addFirst(chatid);
        }
        KVStorage.setCustomValue("AIBOT-TOP:" + user, StringUtils.join(ids, ","));

        return RespBody.ok();
    }

    private static LinkedList<ID> getUserTopChats(ID user) {
        String top = StringUtils.defaultString(KVStorage.getCustomValue("AIBOT-TOP:" + user), "");
        LinkedList<ID> ids = new LinkedList<>();
        for (String s : top.split(",")) {
            if (ID.isId(s)) ids.add(ID.valueOf(s));
        }
        return ids;
    }

    private void addChatGroup(JSONArray data, String group, List<Object[]> items) {
        if (items.isEmpty()) return;

        JSONArray itemsJson = new JSONArray();
        for (Object[] c : items) {
            itemsJson.add(JSONUtils.toJSONObject(
                    new String[]{"chatid", "subject", "modifiedOn", "answering"},
                    new Object[]{c[0], c[1], ((Date) c[2]).getTime(), ChatManager.isChatRunning((ID) c[0])}));
        }

        data.add(JSONUtils.toJSONObject(
                new String[]{"group", "items"},
                new Object[]{group, itemsJson}));
    }

    @PostMapping("post/chat-rename")
    public RespBody chatRename(HttpServletRequest req) {
        ID chatid = getOwnedChatIdNotNull(req);
        String subject = getParameterNotNull(req, "s");

        Record r = EntityHelper.forUpdate(chatid, getRequestUser(req));
        r.setString("subject", subject);
        Application.getCommonsService().update(r);

        return RespBody.ok();
    }

    @PostMapping("post/chat-feedback")
    public RespBody chatFeedback(HttpServletRequest req) {
        ID chatid = getOwnedChatIdNotNull(req);
        String type = getParameterNotNull(req, "type");
        String comment = getParameter(req, "comment");

        ChatLogger chatLogger = ChatManager.getChat(chatid).chatLogger();
        if (!chatLogger.feedback(type, comment)) return RespBody.error();
        return RespBody.ok();
    }
}
