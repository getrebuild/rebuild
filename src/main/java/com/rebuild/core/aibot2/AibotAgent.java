/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.openai.client.OpenAIClient;
import com.openai.models.chat.completions.ChatCompletionTool;
import com.rebuild.core.aibot2.tool.ToolDefs;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.rebuild.core.support.ConfigurationItem.AibotDSSecret;
import static com.rebuild.core.support.ConfigurationItem.AibotDSUrl;
import static com.rebuild.core.support.ConfigurationItem.AibotMemoryRounds;
import static com.rebuild.core.support.ConfigurationItem.AibotReasoningEffort;
import static com.rebuild.core.support.ConfigurationItem.AibotReplyStyle;
import static com.rebuild.core.support.ConfigurationItem.AibotTemperature;
import static com.rebuild.core.support.ConfigurationItem.AibotTopP;
import static com.rebuild.core.support.RebuildConfiguration.get;
import static org.apache.commons.lang3.StringUtils.defaultIfBlank;

/**
 * AI Agent 资源封装层
 * <p>不同 Agent 可组合不同资源形成差异化能力
 *
 * @author Zixin
 * @since 4.1
 */
@Slf4j
public class AibotAgent implements Serializable {
    private static final long serialVersionUID = 8175557470623996356L;

    @Getter
    @Setter
    @Accessors(chain = true)
    private ID agentId;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String name;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String icon;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String model;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String asrModel;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String visionModel;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String dsUrl;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String dsSecret;

    // 指定的模型配置已停用或已删除时的错误信息
    @Getter
    @Setter
    @Accessors(chain = true)
    private String modelConfigError;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String prompt;

    // 能力范围（知识库/工具/技能）统一语义：null 表示默认不限制，空集合表示自定义但未选中任何项
    @Getter
    @Setter
    @Accessors(chain = true)
    private Set<ID> knowledgeBases;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Set<String> tools;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Set<String> skills;

    // 协作智能体（主智能体可并行咨询的子智能体）
    @Getter
    @Setter
    @Accessors(chain = true)
    private List<SubAgentDef> subAgents;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Double temperature;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Double topP;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String reasoningEffort;

    @Getter
    @Setter
    @Accessors(chain = true)
    private String replyStyle;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Long memoryRounds;

    @Getter
    @Setter
    @Accessors(chain = true)
    private Long dailyTokenLimit;
    @Getter
    @Setter
    @Accessors(chain = true)
    private Long monthlyTokenLimit;

    @Getter
    @Setter
    @Accessors(chain = true)
    private boolean allowNewChat;
    @Getter
    @Setter
    @Accessors(chain = true)
    private boolean allowUpload;
    @Getter
    @Setter
    @Accessors(chain = true)
    private boolean allowSkill;
    @Getter
    @Setter
    @Accessors(chain = true)
    private boolean hideReasoning;

    public OpenAIClient client() {
        if (StringUtils.isBlank(dsUrl) && StringUtils.isBlank(dsSecret)) return Config.getClient();

        return Config.getClient(
                defaultIfBlank(dsUrl, Config.getServerUrl(null)),
                defaultIfBlank(dsSecret, Config.getSecret()));
    }

    public static AibotAgent defaultAgent() {
        return new AibotAgent().setName("default");
    }

    public boolean available() {
        if (StringUtils.isNotBlank(modelConfigError)) return false;
        String url = defaultIfBlank(dsUrl, get(AibotDSUrl));
        String secret = defaultIfBlank(dsSecret, get(AibotDSSecret));
        return StringUtils.isNotBlank(url) && StringUtils.isNotBlank(secret);
    }

    public boolean usable() {
        return available() && StringUtils.isNotBlank(model());
    }

    public static AibotAgent defaultAgent(String model, String prompt) {
        return new AibotAgent().setName("default").setModel(model).setPrompt(prompt);
    }

    public String model() {
        return model != null ? model : Config.getDefModel();
    }

    public String asrModel() {
        return asrModel != null ? asrModel : Config.getAsrModel();
    }

    /**
     * 视觉模型：智能体 > 全局，均未配置返回 null（不启用）
     *
     * @return
     */
    public String visionModel() {
        return defaultIfBlank(visionModel, Config.getVisionModel());
    }

    /**
     * 主模型是否直接看图：需配置视觉模型且与使用模型同名，否则由视觉模型转换文字
     *
     * @return
     */
    public boolean visionNative() {
        String vision = StringUtils.trimToNull(visionModel());
        return available() && vision != null && vision.equals(StringUtils.trimToNull(model()));
    }

    public Double temperature() {
        Double v = (temperature != null) ? temperature : parseDouble(get(AibotTemperature), "temperature");
        return (v != null && v >= 0 && v <= 2) ? v : null;
    }

    public Double topP() {
        Double v = topP != null ? topP : parseDouble(get(AibotTopP), "topP");
        return (v != null && v >= 0 && v <= 1) ? v : null;
    }

    public String reasoningEffort() {
        String v = StringUtils.trimToNull(defaultIfBlank(reasoningEffort, get(AibotReasoningEffort)));
        if (v == null) return null;
        v = v.toLowerCase();
        return ("low".equals(v) || "medium".equals(v) || "high".equals(v)) ? v : null;
    }

    public String replyStyle() {
        return StringUtils.trimToNull(defaultIfBlank(replyStyle, get(AibotReplyStyle)));
    }

    public Long memoryRounds() {
        Long v = memoryRounds != null ? memoryRounds : parseLong(get(AibotMemoryRounds), "memoryRounds");
        return (v != null && v > 0) ? v : null;
    }

    public Long dailyTokenLimit() {
        return (dailyTokenLimit != null && dailyTokenLimit > 0) ? dailyTokenLimit : null;
    }

    public Long monthlyTokenLimit() {
        return (monthlyTokenLimit != null && monthlyTokenLimit > 0) ? monthlyTokenLimit : null;
    }

    public List<ChatCompletionTool> tools() {
        return ToolDefs.tools(this);
    }

    public boolean hasSubAgents() {
        return !CollectionUtils.isEmpty(subAgents);
    }

    public String buildSystemPrompt(String skillName) {
        return SystemPromptBuilder.build(
                Config.getBasePrompt(), prompt, replyStyle(), allowedSkill(skillName), tools, subAgents);
    }

    public String allowedSkill(String skillName) {
        // skills 为 null 表示默认不限制技能，空集合会过滤掉全部技能（返回 null）
        if (StringUtils.isBlank(skillName) || skills == null) return skillName;

        List<String> allowed = new ArrayList<>();
        for (String n : skillName.split(",")) {
            String name = n.trim();
            for (String s : skills) {
                if (s.equalsIgnoreCase(name)) {
                    allowed.add(s);
                    break;
                }
            }
        }
        return allowed.isEmpty() ? null : String.join(",", allowed);
    }

    private static Double parseDouble(String v, String name) {
        if (StringUtils.isBlank(v)) return null;
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            log.warn("Invalid AI param {} = {}", name, v);
            return null;
        }
    }

    private static Long parseLong(String v, String name) {
        if (StringUtils.isBlank(v)) return null;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException ex) {
            log.warn("Invalid AI param {} = {}", name, v);
            return null;
        }
    }

    /**
     * 协作智能体定义
     */
    public static class SubAgentDef implements Serializable {
        private static final long serialVersionUID = 1L;

        @Getter
        @Setter
        private String id;

        @Getter
        @Setter
        private String role;

        public SubAgentDef() {}

        public SubAgentDef(String id, String role) {
            this.id = id;
            this.role = role;
        }
    }
}
