/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.configuration.ConfigNotFoundException;
import com.rebuild.core.configuration.general.ShareToManager;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.rebuild.core.support.ConfigurationItem.AibotName;

/**
 * Agent 加载入口（读取走 AibotConfigManager 缓存）
 *
 * @author Zixin
 * @since 4.1
 */
@Slf4j
public class AgentDefs {

    /**
     * @param agentId
     * @return
     */
    public static AibotAgent getAgentQuietly(ID agentId) {
        try {
            return getAgent(agentId);
        } catch (ConfigNotFoundException ignored) {}
        return null;
    }

    /**
     * 获取指定 Agent
     *
     * @param agentId
     * @return
     */
    public static AibotAgent getAgent(ID agentId) {
        ConfigBean cb = AibotConfigManager.instance.getConfigById(agentId, AibotConfigManager.TYPE_AGENT);
        if (cb == null) throw new ConfigNotFoundException(agentId);

        JSONObject conf = (JSONObject) cb.getJSON("config");
        AibotAgent agent = new AibotAgent()
                .setAgentId(agentId)
                .setName(StringUtils.defaultIfBlank(cb.getString("name"), RebuildConfiguration.get(AibotName)))
                .setIcon(conf.getString("icon"))
                .setModel(conf.getString("AibotBaseDefModel"))
                .setAsrModel(conf.getString("AibotAsrModel"))
                .setVisionModel(conf.getString("AibotVisionModel"))
                .setDsUrl(conf.getString("AibotDSUrl"))
                .setDsSecret(conf.getString("AibotDSSecret"))
                .setPrompt(conf.getString("AibotBasePrompt"))
                .setKnowledgeBases(toIds(conf.getJSONArray("knowledgeBases")))
                .setTools(toSet(conf.getJSONArray("tools")))
                .setSkills(toSet(conf.getJSONArray("skills")))
                .setSubAgents(toSubAgents(conf.getJSONArray("subAgents"), agentId))
                .setTemperature(conf.getDouble("AibotTemperature"))
                .setTopP(conf.getDouble("AibotTopP"))
                .setReasoningEffort(conf.getString("AibotReasoningEffort"))
                .setReplyStyle(conf.getString("AibotReplyStyle"))
                .setMemoryRounds(conf.getLong("AibotMemoryRounds"))
                .setDailyTokenLimit(conf.getLong("dailyTokenLimit"))
                .setMonthlyTokenLimit(conf.getLong("monthlyTokenLimit"))
                .setAllowNewChat(Boolean.TRUE.equals(conf.getBoolean("allowNewChat")))
                .setAllowUpload(Boolean.TRUE.equals(conf.getBoolean("allowUpload")))
                .setAllowSkill(Boolean.TRUE.equals(conf.getBoolean("allowSkill")))
                .setHideReasoning(Boolean.TRUE.equals(conf.getBoolean("hideReasoning")));
        applyModelConfig(agent, conf);
        return agent;
    }

    // 智能体引用模型配置或跟随默认模型时，模型相关参数全部以模型配置为准
    private static void applyModelConfig(AibotAgent agent, JSONObject conf) {
        String modelConfigId = conf.getString("modelConfigId");
        boolean referenced = ID.isId(modelConfigId);
        ConfigBean cb = referenced
                ? AibotConfigManager.instance.getConfigById(
                ID.valueOf(modelConfigId), AibotConfigManager.TYPE_MODEL)
                : null;

        // 指定了模型配置但已停用或删除时报错，不静默回落到默认模型
        if (referenced && cb == null) {
            agent.setModelConfigError(Language.L("智能体模型配置已停用或已删除"));
            return;
        }

        // 未指定且未使用旧版模型参数时，跟随默认模型配置
        if (cb == null && !AibotConfigManager.hasLegacyModelConfig(conf)) {
            cb = AibotConfigManager.instance.getDefaultModelConfig();
        }
        if (cb == null) return;

        JSONObject modelConf = (JSONObject) cb.getJSON("config");
        if (modelConf == null) return;

        // 思考强度以智能体自身设置为先，留空时跟随模型配置
        String reasoningEffort = StringUtils.defaultIfBlank(
                agent.getReasoningEffort(), modelConf.getString("AibotReasoningEffort"));

        agent.setDsUrl(modelConf.getString("AibotDSUrl"))
                .setDsSecret(modelConf.getString("AibotDSSecret"))
                .setModel(modelConf.getString("AibotBaseDefModel"))
                .setVisionModel(modelConf.getString("AibotVisionModel"))
                .setAsrModel(modelConf.getString("AibotAsrModel"))
                .setTemperature(modelConf.getDouble("AibotTemperature"))
                .setTopP(modelConf.getDouble("AibotTopP"))
                .setReasoningEffort(reasoningEffort);
    }

    /**
     * 获取指定智能体并校验对用户是否可用
     *
     * @param agentId 智能体 ID 字面量，空表示未指定
     * @param user 校验用户
     * @return null 表示未指定智能体
     * @throws AiBotException 智能体不存在或不可用
     */
    public static AibotAgent getAvailableAgent(String agentId, ID user) {
        if (StringUtils.isBlank(agentId)) return null;

        if (!ID.isId(agentId)
                || !AibotConfigManager.instance.isAgentAvailable(ID.valueOf(agentId), user)) {
            throw new AiBotException(Language.L("智能体不存在或不可用") + ":" + agentId);
        }
        return getAgent(ID.valueOf(agentId));
    }

    /**
     * 是否存在对指定用户可用的智能体
     *
     * @param user null 表示不校验共享范围
     * @return
     */
    public static boolean hasUsableAgent(ID user) {
        for (ConfigBean cb : AibotConfigManager.instance.getAgentConfigs()) {
            if (Boolean.TRUE.equals(cb.getBoolean("isDisabled"))) continue;
            if (cb.getJSON("config") == null) continue;
            if (user != null && !ShareToManager.isShareTo(cb.getString("shareTo"), user)) continue;

            if (getAgent(cb.getID("id")).usable()) return true;
        }
        return false;
    }

    // 能力配置统一语义：null（未配置）表示默认不限制，空数组表示自定义但未选中任何项
    private static Set<ID> toIds(JSONArray array) {
        if (array == null) return null;

        Set<ID> ids = new HashSet<>();
        for (Object o : array) {
            String s = o == null ? null : o.toString();
            if (ID.isId(s)) ids.add(ID.valueOf(s));
        }
        return ids;
    }

    // 与 toIds 一致：null 表示默认不限制，空集合表示自定义但未选中任何技能/工具
    private static Set<String> toSet(JSONArray array) {
        if (array == null) return null;

        Set<String> set = new HashSet<>();
        for (Object o : array) {
            if (o != null) set.add(o.toString());
        }
        return set;
    }

    // 协作智能体：校验 ID、跳过自身、去重、限制数量与角色说明长度
    private static List<AibotAgent.SubAgentDef> toSubAgents(JSONArray array, ID selfId) {
        if (CollectionUtils.isEmpty(array)) return null;

        List<AibotAgent.SubAgentDef> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < array.size() && list.size() < 8; i++) {
            Object item = array.get(i);
            if (!(item instanceof JSONObject)) continue;

            String id = ((JSONObject) item).getString("id");
            if (!ID.isId(id)) continue;
            id = ID.valueOf(id).toLiteral();
            if (selfId != null && id.equalsIgnoreCase(selfId.toLiteral())) continue;
            if (!seen.add(id)) continue;

            String role = StringUtils.left(
                    StringUtils.trimToNull(((JSONObject) item).getString("role")), 60);
            list.add(new AibotAgent.SubAgentDef(id, role));
        }
        return list.isEmpty() ? null : list;
    }
}
