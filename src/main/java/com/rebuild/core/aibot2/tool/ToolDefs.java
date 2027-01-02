/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.openai.models.chat.completions.ChatCompletionTool;
import com.rebuild.core.Application;
import com.rebuild.core.DefinedException;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.ChatLogger;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.core.privileges.AdminGuard;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.service.approval.ApprovalException;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.CommandArgs;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.rebuild.core.aibot2.tool.ToolHelper.compactJson;
import static com.rebuild.core.support.CommandArgs._AiBotDisOnDemand;

/**
 * @author Zixin
 * @since 2026/6/9
 */
@Slf4j
public class ToolDefs {

    public static final String TOOL_DELEGATE_AGENTS = "DelegateAgents";
    public static final String TOOL_LOAD_TOOLS = "LoadTools";

    // 按需下发工具通过 isOnDemand 声明；传 _AiBotDisOnDemand 可关闭按需，全部工具常驻
    private static final boolean DISABLE_ON_DEMAND = CommandArgs.getBoolean(_AiBotDisOnDemand);

    private static final String DISABLED_TOOL_MESSAGE = "该工具已被系统管理员禁用，当前不可用。"
            + "请告知用户此功能未开放，可联系系统管理员开启，勿再重试或改用其他工具绕行";

    private static final Map<String, JSONObject> TOOL_JSON_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Tool> TOOL_MAP = new LinkedHashMap<>();
    private static final Tool LOAD_TOOLS_TOOL = new LoadTools();

    static {
        register(new ListEntities());
        register(new ListCharts());
        register(new ListConfigs());
        register(new FetchUrl());
        register(new SuggestCustom());
        register(new SearchHelp());
        register(new UploadFile());
        register(new ReadFile());
        register(new QueryRecords());
        register(new HistoryChats());
        register(new GetRecord());
        register(new StatisticsData());
        register(new UpsertRecord());
        register(new TransformRecord());
        register(new QueryClassification());
        register(new CreateFeed());
        register(new SendMessage());
        register(new CreateProjectTask());
        register(new ExportReport());
        register(new WriteFile());
        register(new ApproveRecord());
        register(new SearchKnowledge());
        register(new ReadWikiPage());
        register(new ScheduleTask());
        register(new UserMemory());
        register(new BuildSkill());
        register(new GetConfigSchema());
        register(new BuildFilter());
        register(new BuildChart());
        register(new BuildEntity());
        register(new BuildField());
        register(new BuildFormLayout());
        register(new BuildListLayout());
        register(new BuildNavMenu());
        register(new BuildAviatorFormula());
        // @rbv
        register(new BuildApproval());
        register(new BuildTrigger());
        register(new BuildAiflow());
        register(new BuildTransform());
        register(new BuildReportTemplate());
        register(new BuildApp());
        register(new BuildFrontJsCode());
        register(new BuildDeleteEntity());
        register(new BuildDeleteField());
        register(new BuildMinAppPage());
        register(new DelegateAgents());
    }

    /**
     * @param tool
     */
    public static void register(Tool tool) {
        String name = tool.getClass().getSimpleName();
        TOOL_MAP.put(name, tool);
        log.info("Tool registered : {}", name);
    }

    /**
     * 获取可用工具
     *
     * @return
     */
    public static List<ChatCompletionTool> tools() {
        return tools(null);
    }

    /**
     * 获取可用工具
     *
     * @param agent
     * @return
     */
    public static List<ChatCompletionTool> tools(AibotAgent agent) {
        return tools(agent, null);
    }

    /**
     * @param agent
     * @param loadedTools 已按需加载的工具名称，可为 null
     * @return
     */
    public static List<ChatCompletionTool> tools(AibotAgent agent, Set<String> loadedTools) {
        boolean anonymous = AibotContextHolder.isAnonymous();
        // 管理员专属工具不提供给非管理员
        boolean isAdmin = isCurrentAdmin();

        // agentTools 为 null 表示默认不限制（全部工具），空集合表示自定义但未选中任何工具
        Set<String> agentTools = agent != null ? agent.getTools() : null;
        // 协作工具不进入智能体普通工具白名单，配置了协作智能体且处于主智能体层级时自动提供
        boolean canDelegate = agent != null && agent.hasSubAgents()
                && AibotContextHolder.getDelegateDepth() == 0;
        Set<String> loadable = eligibleOnDemandTools(agent);

        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        // 禁用工具仍发送给模型，调用时由 execute 拦截并返回禁用说明，
        // 使模型能向用户解释功能未开放（与 RbvTool 商业版提示同模式）
        List<ChatCompletionTool> tools = all.entrySet().stream()
                .filter(e -> !isOnDemand(attrs, e.getKey(), e.getValue())
                        || (loadedTools != null && loadedTools.contains(e.getKey()) && loadable.contains(e.getKey())))
                .filter(e -> isAccessible(attrs, e.getKey(), e.getValue(), anonymous, isAdmin))
                .filter(e -> {
                    if (TOOL_DELEGATE_AGENTS.equals(e.getKey())) return canDelegate;
                    if (agentTools == null || agentTools.contains(e.getKey())) return true;
                    return isDependencyEnabled(e.getValue())
                            && !isToolDisabled(attrs, all, e.getValue(), e.getKey(), agentTools);
                })
                .map(e -> e.getValue().def())
                .collect(Collectors.toList());
        if (loadable.stream().anyMatch(n -> loadedTools == null || !loadedTools.contains(n))) {
            tools.add(LOAD_TOOLS_TOOL.def());
        }
        return tools;
    }

    /**
     * 合并内置工具与自定义工具（按配置动态实例化，配置变更清缓存后自动生效）
     *
     * @return
     */
    static Map<String, Tool> allTools() {
        Map<String, Tool> all = new LinkedHashMap<>(TOOL_MAP);
        for (ConfigBean cb : AibotConfigManager.instance.getCustomToolConfigs()) {
            Object config = cb.getObject("config");
            if (!(config instanceof JSONObject)) continue;

            JSONObject conf = (JSONObject) config;
            String toolType = StringUtils.trimToNull(conf.getString("toolType"));
            String suffix = StringUtils.trimToNull(conf.getString("suffix"));
            CustomTool customTool = CustomToolRegistry.get(toolType);
            if (customTool == null || StringUtils.isBlank(suffix)) {
                log.warn("Invalid custom tool config : {}", cb.getID("id"));
                continue;
            }

            String toolName = CustomTool.toolName(customTool.type(), suffix);
            if (all.containsKey(toolName)) {
                log.warn("Duplicate custom tool name : {}", toolName);
                continue;
            }
            boolean disabled = Boolean.TRUE.equals(cb.getBoolean("isDisabled"));
            CustomTool instance = CustomToolRegistry.newInstance(
                    customTool, cb.getID("id"), toolName, suffix, conf, disabled);
            if (instance == null) {
                log.warn("Unable to instantiate custom tool : {} ({})", toolName, cb.getID("id"));
                continue;
            }
            all.put(toolName, instance);
        }
        return all;
    }

    /**
     * @param toolName
     * @return 是否为内置工具
     */
    public static boolean isBuiltinToolName(String toolName) {
        return TOOL_MAP.containsKey(toolName);
    }

    /**
     * @param toolName
     * @return 是否为按需加载工具
     */
    public static boolean isOnDemandTool(String toolName) {
        return isOnDemand(getToolsAttrs(), toolName, allTools().get(toolName));
    }

    private static boolean isOnDemand(JSONObject attrs, String toolName, Tool tool) {
        return tool != null && !DISABLE_ON_DEMAND && isOnDemandAttr(attrs, toolName, tool);
    }

    /**
     * 工具属性配置（按工具名覆盖类默认值），无效配置返回 null
     *
     * @return
     */
    private static JSONObject getToolsAttrs() {
        String value = RebuildConfiguration.get(ConfigurationItem.AibotToolsAttrs);
        if (StringUtils.isBlank(value)) return null;
        try {
            JSON parsed = JSONUtils.parseSafe(value);
            if (parsed instanceof JSONObject) return (JSONObject) parsed;
            log.warn("Invalid AibotToolsAttrs : {}", value);
        } catch (Exception ex) {
            log.warn("Invalid AibotToolsAttrs : {}", value, ex);
        }
        return null;
    }

    private static Boolean toolAttr(JSONObject attrs, String toolName, String key) {
        if (attrs == null) return null;
        Object item = attrs.get(toolName);
        if (!(item instanceof JSONObject)) return null;
        Object value = ((JSONObject) item).get(key);
        return value instanceof Boolean ? (Boolean) value : null;
    }

    static boolean isDisabledAttr(JSONObject attrs, String toolName) {
        Boolean attr = toolAttr(attrs, toolName, "disabled");
        return attr != null && attr;
    }

    private static boolean isAnonymous(JSONObject attrs, String toolName, Tool tool) {
        if (tool instanceof CustomTool) return ((CustomTool) tool).attrBoolean("anonymous", false);
        // 仅工具本身可匿名时才可被管理员关闭，管理员/个人工具等不可匿名
        if (tool == null || !tool.isAnonymous()) return false;
        Boolean attr = toolAttr(attrs, toolName, "anonymous");
        return attr != null ? attr : true;
    }

    private static boolean isOnDemandAttr(JSONObject attrs, String toolName, Tool tool) {
        Boolean attr = toolAttr(attrs, toolName, "onDemand");
        return attr != null ? attr : tool.isOnDemand();
    }

    private static boolean isNeedConfirm(JSONObject attrs, String toolName, Tool tool) {
        if (tool == null) return false;
        if (tool instanceof CustomTool) {
            Boolean attr = ((CustomTool) tool).attr("needConfirm");
            return attr != null ? attr : tool.isNeedConfirm();
        }
        // 仅工具本身支持二次确认时才可被管理员关闭
        if (!tool.isNeedConfirm()) return false;
        Boolean attr = toolAttr(attrs, toolName, "needConfirm");
        return attr != null ? attr : true;
    }

    /**
     * 供自定义工具生成定义时判断是否注入确认参数
     *
     * @param toolName
     * @param tool
     * @return
     */
    static boolean isNeedConfirm(String toolName, Tool tool) {
        return isNeedConfirm(getToolsAttrs(), toolName, tool);
    }

    /**
     * 当前身份是否管理员（匿名场景恒为非管理员）
     */
    private static boolean isCurrentAdmin() {
        return !AibotContextHolder.isAnonymous()
                && UserContextHolder.getUser(true) != null
                && UserHelper.isAdmin(UserContextHolder.getUser());
    }

    /**
     * 判断工具是否允许当前身份访问（管理员守卫、不可匿名守卫）
     */
    static boolean isAccessible(JSONObject attrs, String toolName, Tool tool, boolean anonymous, boolean isAdmin) {
        if (!isAdmin && tool instanceof AdminGuard) {
            return false;
        }
        if (anonymous && !isAnonymous(attrs, toolName, tool)) {
            return false;
        }
        return true;
    }

    /**
     * 当前身份与智能体下可加载的按需工具名称
     *
     * @param agent
     * @return
     */
    static Set<String> eligibleOnDemandTools(AibotAgent agent) {
        if (DISABLE_ON_DEMAND) return Collections.emptySet();

        boolean anonymous = AibotContextHolder.isAnonymous();
        boolean isAdmin = isCurrentAdmin();
        // agentTools 为 null 表示默认不限制（全部工具），空集合表示自定义但未选中任何工具
        Set<String> agentTools = agent != null ? agent.getTools() : null;

        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        Set<String> names = new LinkedHashSet<>();
        for (Map.Entry<String, Tool> e : all.entrySet()) {
            Tool tool = e.getValue();
            if (!isOnDemand(attrs, e.getKey(), tool)) continue;
            if (!isAccessible(attrs, e.getKey(), tool, anonymous, isAdmin)) continue;
            if (isDependencyEnabled(tool)) {
                if (!isToolDisabled(attrs, all, tool, e.getKey(), agentTools)) names.add(e.getKey());
            } else if (agentTools == null || agentTools.contains(e.getKey())) {
                names.add(e.getKey());
            }
        }
        return names;
    }

    /**
     * 判断异常链中是否包含系统已知业务异常（DefinedException 及其子类，或 ApprovalException）
     *
     * @param ex
     * @return
     */
    private static boolean isKnownBusinessException(Throwable ex) {
        Throwable cause = ex;
        while (cause != null) {
            if (cause instanceof DefinedException || cause instanceof ApprovalException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /**
     * 列出工具定义
     *
     * @param includeDisabled
     * @param includeSchema
     * @return
     */
    public static List<JSONObject> listTools(boolean includeDisabled, boolean includeSchema) {
        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        List<JSONObject> tools = new ArrayList<>();
        for (Map.Entry<String, Tool> e : all.entrySet()) {
            String toolName = e.getKey();
            Tool tool = e.getValue();
            boolean custom = tool instanceof CustomTool;
            boolean attrDisabled = isDisabledAttr(attrs, toolName);
            boolean disabled = attrDisabled || (custom && ((CustomTool) tool).isDisabled());
            if (disabled && !includeDisabled) continue;

            JSONObject toolJson = getToolJson(toolName, all, attrs);
            if (toolJson == null) continue;
            JSONObject funcJson = toolJson.getJSONObject("function");

            boolean adminOnly = tool instanceof AdminGuard;
            boolean anonymousCapable = tool instanceof CustomTool || (!adminOnly && tool.isAnonymous());
            boolean anonymous = isAnonymous(attrs, toolName, tool);

            JSONObject d = new JSONObject(true);
            d.put("name", funcJson.getString("name"));
            d.put("description", funcJson.getString("description"));
            d.put("userDescription", toolJson.getString("userDescription"));
            d.put("needConfirm", isNeedConfirm(attrs, toolName, tool));
            d.put("confirmable", tool.isNeedConfirm());
            d.put("commercial", tool instanceof RbvTool);
            d.put("adminOnly", adminOnly);
            d.put("anonymous", anonymous);
            d.put("anonymousCapable", anonymousCapable);
            d.put("onDemand", isOnDemand(attrs, toolName, tool));
            d.put("attrDisabled", attrDisabled);

            if (custom) {
                CustomTool ci = (CustomTool) tool;
                d.put("custom", true);
                d.put("configId", ci.getConfigId().toString());
                d.put("toolType", ci.type());
                d.put("toolTypeTitle", ci.title());
                d.put("suffix", ci.getSuffix());
                JSONObject safeConfig = JSON.parseObject(ci.getConfig().toJSONString());
                safeConfig.remove(CustomTool.SECRET_KEY);
                d.put("config", safeConfig);
            }

            if (includeDisabled) d.put("disabled", disabled);
            if (includeSchema) d.put("inputSchema", funcJson.getJSONObject("parameters"));
            tools.add(d);
        }
        return tools;
    }

    /**
     * 获取并缓存工具定义 JSON
     *
     * @param toolName
     * @return
     */
    static JSONObject getToolJson(String toolName) {
        return getToolJson(toolName, allTools(), getToolsAttrs());
    }

    private static JSONObject getToolJson(String toolName, Map<String, Tool> tools, JSONObject attrs) {
        Tool tool = tools.get(toolName);
        if (tool instanceof CustomTool) {
            return ((CustomTool) tool).getToolJson();
        }

        boolean needConfirm = tool != null && isNeedConfirm(attrs, toolName, tool);
        String cacheKey = needConfirm ? toolName + ":confirm" : toolName;
        JSONObject c = TOOL_JSON_CACHE.get(cacheKey);
        if (Application.devMode()) c = null;
        if (c != null) return JSON.parseObject(c.toJSONString());

        String d = CommonsUtils.getStringOfRes("aibot2/tool/" + toolName + ".json");
        c = d == null ? null : JSONObject.parseObject(d);
        if (c == null) throw new ToolException("Tool not found: " + toolName);

        if (needConfirm) ConfirmSupport.decorate(c);

        TOOL_JSON_CACHE.put(cacheKey, c);
        return JSON.parseObject(c.toJSONString());
    }

    // 工具执行进度提示的兜底文案
    private static final String TOOL_HINT_DEFAULT = "正在处理...";

    /**
     * 工具执行中的用户可见提示。取 userDescription 首句，描述缺失时回退兜底文案。
     *
     * @param toolName
     * @return
     */
    public static String userHint(String toolName) {
        Tool tool = allTools().get(toolName);
        if (tool == null && !TOOL_LOAD_TOOLS.equals(toolName)) return TOOL_HINT_DEFAULT;

        String desc = firstUserDescription(getToolJson(toolName));
        if (desc == null) return TOOL_HINT_DEFAULT;

        if (desc.length() > 24) desc = CommonsUtils.maxstr(desc, 24) + "...";
        return StringUtils.defaultIfBlank(desc, TOOL_HINT_DEFAULT);
    }

    /**
     * 供 AI 能力摘要用的短描述（拼装系统提示词的 capabilities，与用户面向的 userDescription、
     * 工具完整说明 function.description 分离）。优先取工具定义的 aiShortDescription，
     * 缺失时依次回退 function.description、userDescription 的首句。
     *
     * @param toolName
     * @return
     */
    public static String aiShortDescription(String toolName) {
        JSONObject json = getToolJson(toolName);
        if (json == null) return null;

        String desc = json.getString("aiShortDescription");
        if (StringUtils.isNotBlank(desc)) return desc.trim();

        JSONObject function = json.getJSONObject("function");
        String first = function == null ? null : firstSentence(function.getString("description"));
        return first != null ? first : firstUserDescription(json);
    }

    /**
     * @param json
     * @return userDescription 首句（已去除工具类型标记），缺失返回 null
     */
    private static String firstUserDescription(JSONObject json) {
        return json == null ? null : firstSentence(json.getString("userDescription"));
    }

    /**
     * @param text
     * @return 首个句号前的内容，缺失返回 null
     */
    private static String firstSentence(String text) {
        if (StringUtils.isBlank(text)) return null;
        return StringUtils.substringBefore(text, "。").trim();
    }

    /**
     * 工具是否被禁用
     *
     * @param toolName
     * @return
     */
    public static boolean isToolDisabled(String toolName) {
        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        return isToolDisabled(attrs, all, all.get(toolName), toolName, null);
    }

    /**
     * 工具是否对指定 agent 不可用。agent 配置了工具白名单时以白名单为准，
     * 即工具禁用属性仅约束未配置白名单的默认 agent；自定义工具自身停用始终生效
     *
     * @param toolName
     * @param agentTools null 表示默认 agent（未配置白名单）
     * @return
     */
    public static boolean isToolDisabled(String toolName, Set<String> agentTools) {
        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        return isToolDisabled(attrs, all, all.get(toolName), toolName, agentTools);
    }

    static boolean isDependencyEnabled(Tool tool) {
        String[] enabledBy = tool == null ? null : tool.enabledByTools();
        return enabledBy != null && enabledBy.length > 0;
    }

    private static boolean isToolDisabled(JSONObject attrs, Map<String, Tool> all,
            Tool tool, String toolName, Set<String> agentTools) {
        String[] enabledBy = tool == null ? null : tool.enabledByTools();
        if (enabledBy != null && enabledBy.length > 0) {
            for (String upstream : enabledBy) {
                Tool upstreamTool = all.get(upstream);
                if (upstreamTool != null && !isToolDisabled(attrs, all, upstreamTool, upstream, agentTools)) {
                    return false;
                }
            }
            return true;
        }

        boolean customDisabled = tool instanceof CustomTool && ((CustomTool) tool).isDisabled();
        if (agentTools != null) return !agentTools.contains(toolName) || customDisabled;
        return isDisabledAttr(attrs, toolName) || customDisabled;
    }

    /**
     * 当前请求可用的用户工具名称。用于生成能力介绍：
     * 过滤未授权工具（全局禁用或智能体白名单外），以及当前身份不可用的管理/不可匿名工具。
     *
     * @param agentTools
     * @return
     */
    public static Set<String> enabledToolNames(Set<String> agentTools) {
        boolean anonymous = AibotContextHolder.isAnonymous();
        boolean isAdmin = isCurrentAdmin();

        // 协作工具由系统在主智能体层级自动提供，不受智能体工具白名单约束，
        // 此处与 tools() 保持一致，避免能力清单漏报使模型误以为该能力不可用
        AibotAgent agent = AibotContextHolder.getAgent();
        boolean canDelegate = agent != null && agent.hasSubAgents()
                && AibotContextHolder.getDelegateDepth() == 0;

        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();
        Set<String> names = new LinkedHashSet<>();
        for (Map.Entry<String, Tool> e : all.entrySet()) {
            Tool tool = e.getValue();
            if (TOOL_DELEGATE_AGENTS.equals(e.getKey())) {
                if (!canDelegate) continue;
            } else {
                if (isToolDisabled(attrs, all, tool, e.getKey(), agentTools)) continue;
            }
            if (!isAccessible(attrs, e.getKey(), tool, anonymous, isAdmin)) continue;
            names.add(e.getKey());
        }
        return names;
    }

    /**
     * 当前请求 agent 的工具白名单，null 表示默认（不限制工具），空集合表示自定义但未选中任何工具
     *
     * @return
     */
    public static Set<String> currentAgentTools() {
        AibotAgent agent = AibotContextHolder.getAgent();
        return agent == null ? null : agent.getTools();
    }

    /**
     * 根据名称执行工具
     *
     * @param toolName
     * @param arguments
     * @return
     */
    public static String execute(String toolName, String arguments) {
        return execute(toolName, arguments, null);
    }

    /**
     * 根据名称执行工具，可附带 ChatLogger 记录会话日志
     *
     * @param toolName
     * @param arguments
     * @param chatLogger 可为 null
     * @return
     */
    public static String execute(String toolName, String arguments, ChatLogger chatLogger) {
        ID user = UserContextHolder.getUser();
        ID restoreAiSource = AibotContextHolder.setSource(chatLogger != null ? chatLogger.getChatid() : null);
        JSONObject attrs = getToolsAttrs();
        Map<String, Tool> all = allTools();

        try {
            Tool tool = TOOL_LOAD_TOOLS.equals(toolName) ? LOAD_TOOLS_TOOL : all.get(toolName);
            if (tool == null) {
                log.warn("Tool not found : {}", toolName);
                throw new KnownToolException("Tool not found: " + toolName);
            }

            if (TOOL_DELEGATE_AGENTS.equals(toolName)) {
                AibotAgent agent = AibotContextHolder.getAgent();
                if (agent == null || !agent.hasSubAgents() || AibotContextHolder.getDelegateDepth() > 0) {
                    log.warn("Delegate agents not allowed : {}", toolName);
                    throw new KnownToolException("当前会话不支持智能体协作");
                }
                if (isDisabledAttr(attrs, toolName)) {
                    log.warn("Tool disabled : {}", toolName);
                    throw new KnownToolException(DISABLED_TOOL_MESSAGE);
                }
            } else if (!TOOL_LOAD_TOOLS.equals(toolName)
                    && isToolDisabled(attrs, all, tool, toolName, currentAgentTools())) {
                log.warn("Tool disabled : {}", toolName);
                throw new KnownToolException(DISABLED_TOOL_MESSAGE);
            }

            if (!isAccessible(attrs, toolName, tool, AibotContextHolder.isAnonymous(), isCurrentAdmin())) {
                if (tool instanceof AdminGuard) {
                    log.warn("Tool requires admin : {} by {}", toolName, user);
                    throw new KnownToolException("此操作仅限管理员使用");
                }
                log.warn("Tool requires login user : {}", toolName);
                throw new KnownToolException("此操作仅限登录用户使用");
            }

            if (StringUtils.isBlank(arguments)) arguments = "{}";

            log.info("TOOL_CALL {}\n{}", toolName, compactJson(arguments));
            if (chatLogger != null) chatLogger.log("TOOL_CALL " + toolName, arguments);

            try {
                // 仅聊天工具执行强制确认令牌；MCP 与内部嵌套调用（无 chatLogger）保持直接执行
                boolean enforceConfirm = chatLogger != null;
                boolean nativeConfirm = tool.isNeedConfirm();
                boolean needConfirm = isNeedConfirm(attrs, toolName, tool);

                String execArgs;
                if (needConfirm) {
                    execArgs = ConfirmSupport.prepareArgs(toolName, user, arguments, enforceConfirm);
                } else if (nativeConfirm) {
                    // 管理员关闭了该工具的二次确认，直接以 confirmed=true 执行
                    execArgs = ConfirmSupport.forceConfirmed(arguments);
                } else {
                    execArgs = arguments;
                }

                Object res = tool.tool(execArgs);
                String toolRes = res instanceof String ? (String) res : JSON.toJSONString(res);

                toolRes = ConfirmSupport.handleResult(toolName, user, arguments, execArgs, toolRes);

                log.info("TOOL_RESULT {}\n{}", toolName, compactJson(toolRes));
                if (chatLogger != null) chatLogger.log("TOOL_RESULT " + toolName, toolRes);

                JSONObject resultJson = ToolHelper.parseObject(toolRes);
                if (resultJson != null && "ok".equals(resultJson.getString("status"))) {
                    String recordIdStr = resultJson.getString("id");
                    if (ID.isId(recordIdStr)) {
                        ID recordId = ID.valueOf(recordIdStr);
                        AibotContextHolder.addToolAffected(recordId);

                        if (chatLogger != null) {
                            try {
                                Record record = QueryHelper.recordNoFilter(recordId);
                                chatLogger.log("TOOL_RECORD " + toolName, JSON.toJSONString(record));
                            } catch (Exception ignored) {
                                // 查询失败不影响正常流程
                            }
                        }
                    }
                }
                return toolRes;

            } catch (KnownToolException ex) {
                log.warn("TOOL_WARN {}\n{}", toolName, CommonsUtils.getRootMessage(ex));
                throw ex;
            } catch (ToolException ex) {
                log.error("TOOL_ERROR {}\n{}", toolName, CommonsUtils.getRootMessage(ex), ex);
                throw ex;
            } catch (Exception ex) {
                String error = CommonsUtils.getRootMessage(ex);
                log.error("TOOL_ERROR {}\n{}", toolName, error, ex);
                throw new ToolException(error, ex);
            }

        } finally {
            AibotContextHolder.clearSource(restoreAiSource);
        }
    }

    /**
     * 安全执行工具，异常时返回错误信息而非中断会话
     *
     * @param toolName
     * @param arguments
     * @param chatLogger
     * @return
     */
    public static String executeSafely(String toolName, String arguments, ChatLogger chatLogger) {
        String toolResult;
        try {
            toolResult = execute(toolName, arguments, chatLogger);
        } catch (Exception ex) {
            if (isKnownBusinessException(ex)) {
                String message = CommonsUtils.getRootMessage(ex);
                toolResult = "[业务校验错误] 此为系统已知的业务异常，请将以下错误信息如实反馈给用户，"
                        + "不要尝试修改数据或参数以绕过校验。\n错误信息: " + message;
            } else if (ex instanceof KnownToolException) {
                toolResult = ex.getMessage();
            } else {
                toolResult = CommonsUtils.getRootMessage(ex);
            }

            if (chatLogger != null) chatLogger.log("TOOL_RESULT " + toolName, toolResult);
        }
        return toolResult;
    }
}
