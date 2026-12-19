/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.bizz.security.member.Team;
import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.aibot2.tool.ToolDefs;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.RebuildConfiguration;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static com.rebuild.core.aibot2.vector.VectorData.NN;

/**
 * 系统提示词构建。各层以标签包裹，避免指令混杂
 *
 * @author Zixin
 * @since 2026/8/12
 */
@Slf4j
public class SystemPromptBuilder {

    /**
     * 构建分层系统提示词
     *
     * @param basePrompt
     * @param agentPrompt
     * @param replyStyle
     * @param skillName
     * @param agentTools
     * @return
     */
    public static String build(String basePrompt, String agentPrompt, String replyStyle, String skillName, Set<String> agentTools) {
        return build(basePrompt, agentPrompt, replyStyle, skillName, agentTools, null);
    }

    public static String build(String basePrompt, String agentPrompt, String replyStyle, String skillName, Set<String> agentTools, List<AibotAgent.SubAgentDef> subAgents) {
        StringBuilder systemPrompt = new StringBuilder();

        // 助手身份（Agent 会话有专属人设，不注入）
        if (StringUtils.isBlank(agentPrompt)) {
            systemPrompt.append("<assistant_identity>\n")
                    .append(Prompts.render("identity", "name", RebuildConfiguration.get(ConfigurationItem.AibotName)))
                    .append("\n</assistant_identity>");
        }

        // 基础要求 / Agent 提示词（二选一：指定 Agent 时用其提示词替代基础要求，未指定则使用基础要求）
        if (StringUtils.isNotBlank(agentPrompt)) {
            systemPrompt.append("<agent_prompt>\n").append(agentPrompt.trim()).append("\n</agent_prompt>");
        } else if (StringUtils.isNotBlank(basePrompt)) {
            systemPrompt.append("<basic_requirements>\n").append(basePrompt.trim()).append("\n</basic_requirements>");
        }

        // 回复风格（预设提示词片段，未设置则不注入）
        String stylePrompt = buildReplyStylePrompt(replyStyle);
        if (stylePrompt != null) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<reply_style>\n").append(stylePrompt).append("\n</reply_style>");
        }

        // 系统能力（资源文件 + 动态追加工具使用指引）
        String capabilityPrompt = Config.getSystemCapabilityPrompt();
        String searchGuidance = buildSearchToolGuidance(agentTools);
        if (StringUtils.isNotBlank(searchGuidance)) {
            capabilityPrompt = StringUtils.isBlank(capabilityPrompt)
                    ? searchGuidance : capabilityPrompt.trim() + NN + searchGuidance;
        }
        String entityGuidance = buildEntityFieldGuidance(agentTools);
        if (StringUtils.isNotBlank(entityGuidance)) {
            capabilityPrompt = StringUtils.isBlank(capabilityPrompt)
                    ? entityGuidance : capabilityPrompt.trim() + NN + entityGuidance;
        }
        if (StringUtils.isNotBlank(capabilityPrompt)) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<system_capabilities>\n").append(capabilityPrompt.trim()).append("\n</system_capabilities>");
        }

        // 会话上下文（系统信息 + 当前用户信息），内部调用（如文件解析）不注入
        ID user = UserContextHolder.getUser(true);
        boolean isRealUser = user != null && !UserHelper.isSystemUser(user)
                && !AibotContextHolder.isAnonymous() && !AibotContextHolder.isInternalAsk();

        if (isRealUser) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<session_context>\n").append(buildSessionContext(user)).append("\n</session_context>");

            // 用户角色（管理员与普通用户的可用能力不同）
            systemPrompt.append(NN).append("<user_role>\n")
                    .append(Prompts.get(UserHelper.isAdmin(user) ? "role-admin" : "role-user"))
                    .append("\n</user_role>");

            // 定时任务使用指引（工具启用时注入，任务自动执行时不注入以免再次创建任务）
            if (!AibotContextHolder.isNonInteractive()
                    && !ToolDefs.isToolDisabled("ScheduleTask", agentTools)) {
                systemPrompt.append(NN).append("<schedule_task>\n")
                        .append(Prompts.get("schedule-guidance"))
                        .append("\n</schedule_task>");
            }

            // 用户记忆（工具启用时注入使用指引与记忆内容）
            if (!ToolDefs.isToolDisabled("UserMemory", agentTools)) {
                systemPrompt.append(NN).append("<user_memory>\n").append(Prompts.get("memory-guidance"));

                String memoryPrompt = buildMemoryPrompt(user);
                if (StringUtils.isNotBlank(memoryPrompt)) {
                    systemPrompt.append(NN).append(Prompts.get("memory-intro"))
                            .append("\n").append(memoryPrompt);
                }
                systemPrompt.append("\n</user_memory>");
            }
        }

        // 匿名用户（非真实用户，不注入 session/记忆，仅注入角色与限制）
        if (!AibotContextHolder.isInternalAsk() && AibotContextHolder.isAnonymous()) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<user_role>\n")
                    .append(Prompts.get("role-anonymous"))
                    .append("\n</user_role>");
        }

        // 当前可用工具能力（用于回答“你能做什么”，并约束能力介绍）
        if (!AibotContextHolder.isInternalAsk()) {
            String capabilities = buildCapabilityPrompt(ToolDefs.enabledToolNames(agentTools));
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<capabilities>\n").append(capabilities).append("\n</capabilities>");
        }

        // 协作智能体（仅主智能体层级注入，子智能体不可继续委派；放在工具能力之后，优先于工具选择惯性）
        if (subAgents != null && !subAgents.isEmpty() && AibotContextHolder.getDelegateDepth() == 0) {
            String subAgentsPrompt = buildSubAgentsPrompt(subAgents);
            if (StringUtils.isNotBlank(subAgentsPrompt)) {
                if (systemPrompt.length() > 0) systemPrompt.append(NN);
                systemPrompt.append("<sub_agents>\n").append(subAgentsPrompt).append("\n</sub_agents>");
            }
        }

        // 定时任务等非交互执行，提示模型保留二次确认
        if (AibotContextHolder.isNonInteractive()) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<non_interactive>\n")
                    .append(Prompts.get("non-interactive-guidance"))
                    .append("\n</non_interactive>");
        }

        // 回复格式（靠后强化，技能也不得覆盖）
        if (systemPrompt.length() > 0) systemPrompt.append(NN);
        systemPrompt.append("<output_format>\n")
                .append(Prompts.get("output-format"))
                .append("\n</output_format>");

        // 技能（用户指定，业务内容优先；格式与非交互限制仍须遵守）
        String skillPrompt = SkillDefs.getSkillPrompt(skillName);
        if (skillPrompt != null) {
            if (systemPrompt.length() > 0) systemPrompt.append(NN);
            systemPrompt.append("<current_skill>\n")
                    .append(Prompts.render("current-skill", "prompt", skillPrompt.trim()))
                    .append("\n</current_skill>");
        }

        return systemPrompt.toString();
    }

    // 协作智能体清单与委派规则
    private static String buildSubAgentsPrompt(List<AibotAgent.SubAgentDef> subAgents) {
        StringBuilder sb = new StringBuilder("已配置以下协作智能体：");
        ID user = UserContextHolder.getUser(true);
        boolean any = false;
        for (AibotAgent.SubAgentDef def : subAgents) {
            if (def == null || !ID.isId(def.getId())) continue;

            ID subAgentId = ID.valueOf(def.getId());
            if (user != null && !AibotConfigManager.instance.isAgentAvailable(subAgentId, user)) continue;

            AibotAgent agent = AgentDefs.getAgentQuietly(subAgentId);
            if (agent == null) continue;

            any = true;
            sb.append("\n- ").append(StringUtils.defaultIfBlank(agent.getName(), def.getId()));

            String role = StringUtils.trimToNull(def.getRole());
            if (role != null) sb.append("（专长：").append(role).append("）");
            sb.append(" [ID: ").append(def.getId()).append("]");
        }
        if (!any) return null;

        sb.append("\n规则（优先于「工具调用预算」「搜索工具选择」等工具选择规则）：\n")
                .append("- 只要用户问题属于某个协作智能体的专长范围，就必须调用 DelegateAgents 委派，"
                        + "即使你能用自己的同类工具（如 SearchKnowledge、SearchHelp、QueryRecords）直接处理，也不得自行代替回答；"
                        + "协作智能体的知识库、工具与权限只在其内部生效，你的同名工具无法获得这些能力。\n")
                .append("- 只有一个匹配的协作智能体时也必须调用，不必凑够多个，问题看起来简单也不能跳过。\n")
                .append("- 用户明确指定某个协作智能体，或要求使用协作时，必须调用。\n")
                .append("- 只有问题不涉及任何协作智能体专长，且你能直接、准确回答时，才自行回答。\n")
                .append("- 需要多个专业视角或可以并行处理时，一次委派多个，最多 4 个子任务，不要重复咨询同一智能体。\n")
                .append("- 每个子任务必须自包含，写清目标、输入和输出要求，不要假设子智能体能看到当前对话。\n")
                .append("- 子智能体不会向用户反问，需要用户补充信息时先询问用户。\n")
                .append("- 子智能体返回的内容已按 Markdown 组织，汇总时保留其标题、列表、表格与链接结构，只做去重和必要改写，禁止把多行内容合并成一行。\n")
                .append("- 汇总时对比、去重、指出冲突，并注明参考了哪些协作智能体。\n")
                .append("- 需要二次确认的写操作只会生成待确认草稿，其他工具按用户权限执行。");
        return sb.toString();
    }

    /**
     * 构建历史被裁剪的告知片段（记忆轮数生效时由调用方追加到系统提示词末尾）
     *
     * @param rounds 保留的轮数
     * @return
     */
    public static String buildTruncatedHistoryPrompt(Long rounds) {
        return "<truncated_history>\n"
                + Prompts.render("truncated-history", "rounds", rounds)
                + "\n</truncated_history>";
    }

    /**
     * 平铺当前可用工具，由模型根据工具名称和描述自行归类。
     *
     * @param toolNames
     * @return
     */
    private static String buildCapabilityPrompt(Set<String> toolNames) {
        StringBuilder sb = new StringBuilder("当前已启用的工具能力（仅可介绍这些，未列出的可执行能力不可用；标注「按需加载」的工具需先调用 LoadTools 加载定义后才能调用）：");
        boolean any = false;
        for (String tool : toolNames) {
            any = true;
            sb.append("\n- ").append(tool);

            String desc = ToolDefs.capabilityDescription(tool);
            if (StringUtils.isNotBlank(desc)) sb.append("：").append(desc);
            if (ToolDefs.isOnDemandTool(tool)) sb.append("（按需加载）");
        }
        return any ? sb.toString() : "当前没有已启用的外部工具能力，只能基于已有知识回答公开问题。";
    }

    /**
     * 回复风格预设映射
     *
     * @param style 风格标识，可为 null
     * @return 提示词片段，未匹配返回 null
     */
    private static String buildReplyStylePrompt(String style) {
        if (StringUtils.isBlank(style)) return null;

        String key = style.trim().toLowerCase();
        switch (key) {
            case "concise":
            case "detailed":
            case "professional":
            case "friendly":
                break;
            default:
                log.warn("Unknown AI reply style : {}", style);
                return null;
        }

        String prompt = Prompts.get("reply-style-" + key);
        return StringUtils.isBlank(prompt) ? null : prompt;
    }

    /**
     * 根据可用工具动态生成搜索工具选择规则
     *
     * @return
     */
    private static String buildSearchToolGuidance(Set<String> agentTools) {
        boolean knowledgeEnabled = !ToolDefs.isToolDisabled("SearchKnowledge", agentTools);
        boolean helpEnabled = !ToolDefs.isToolDisabled("SearchHelp", agentTools);

        if (!knowledgeEnabled && !helpEnabled) return null;

        String guidance;
        if (knowledgeEnabled && helpEnabled) {
            guidance = Prompts.get("search-guidance-both");
        } else if (knowledgeEnabled) {
            guidance = Prompts.get("search-guidance-knowledge");
        } else {
            guidance = Prompts.get("search-guidance-help");
        }

        if (knowledgeEnabled && !ToolDefs.isToolDisabled("ReadWikiPage", agentTools)) {
            String readGuidance = Prompts.get("search-guidance-read-wiki");
            if (StringUtils.isNotBlank(readGuidance)) {
                guidance = StringUtils.isBlank(guidance)
                        ? readGuidance : guidance.trim() + "\n" + readGuidance;
            }
        }
        return guidance;
    }

    /**
     * 根据可用工具动态生成字段与实体引用规范
     *
     * @param agentTools
     * @return
     */
    private static String buildEntityFieldGuidance(Set<String> agentTools) {
        if (ToolDefs.isToolDisabled("ListEntities", agentTools)) return null;

        return Prompts.get("entity-field-guidance");
    }

    /**
     * 构建会话上下文（系统信息 + 当前用户信息）
     *
     * @param userId
     * @return
     */
    private static String buildSessionContext(ID userId) {
        StringBuilder sb = new StringBuilder();

        // 系统信息
        String appName = RebuildConfiguration.get(ConfigurationItem.AppName);
        String homeUrl = RebuildConfiguration.get(ConfigurationItem.HomeURL);
        sb.append("系统名称: ").append(appName);
        sb.append("\n主页地址: ").append(homeUrl);
        sb.append("\n当前时间: ").append(CalendarUtils.getUTCDateTimeFormat().format(CalendarUtils.now()));

        // 用户信息
        User u = Application.getUserStore().getUser(userId);
        sb.append("\n当前用户: ").append(u.getFullName());
        if (StringUtils.isNotBlank(u.getEmail())) sb.append("\n邮箱: ").append(u.getEmail());
        if (StringUtils.isNotBlank(u.getWorkphone())) sb.append("\n电话: ").append(u.getWorkphone());
        if (u.getOwningDept() != null) sb.append("\n部门: ").append(u.getOwningDept().getName());
        if (u.getOwningRole() != null) sb.append("\n角色: ").append(u.getOwningRole().getName());
        if (!u.getOwningTeams().isEmpty()) {
            StringBuilder teams = new StringBuilder();
            for (Team t : u.getOwningTeams()) {
                if (teams.length() > 0) teams.append("、");
                teams.append(t.getName());
            }
            if (teams.length() > 0) sb.append("\n团队: ").append(teams);
        }

        return sb.toString();
    }

    /**
     * 构建用户记忆注入文本
     *
     * @param user
     * @return
     */
    private static String buildMemoryPrompt(ID user) {
        ConfigBean[] memories = AibotConfigManager.instance.getUserMemoryConfigs(user).clone();
        if (memories.length == 0) return null;

        // level 升序（高档在前），同档按 createdOn 降序（新在前）
        Arrays.sort(memories, (a, b) -> {
            int c = Integer.compare(a.getInteger("level"), b.getInteger("level"));
            if (c != 0) return c;
            return ((Date) b.getObject("createdOn")).compareTo((Date) a.getObject("createdOn"));
        });

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < memories.length; i++) {
            sb.append("- ").append(memories[i].getString("content"));
            if (i < memories.length - 1) sb.append("\n");
        }
        return sb.toString();
    }
}
