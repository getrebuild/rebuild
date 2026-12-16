/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.core.http.StreamResponse;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall;
import com.openai.models.chat.completions.ChatCompletionMessageToolCall;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.services.blocking.chat.ChatCompletionService;
import com.rebuild.core.aibot2.ReasoningExtractor.FeedResult;
import com.rebuild.core.aibot2.ReasoningExtractor.ThinkTagParser;
import com.rebuild.core.aibot2.tool.ToolDefs;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 非流式模型交互执行器（含工具调用循环与思考内容提取）
 *
 * @author Zixin
 * @since 2026/8/18
 */
@Slf4j
public class ChatExecutor {

    static final int MAX_TOOL_ROUNDS = 30;
    static final int MAX_TOOL_HISTORY_CHARS = 65535;
    static final int MAX_TOOL_IMAGES = 3;
    static final String ROUNDS_LIMIT_NOTICE = "\n\n（本次对话的工具调用轮次已达上限，任务可能未完成。请发送\"继续\"以完成剩余步骤。）";
    static final String TRUNCATED_NOTICE = "\n\n（本次回答因达到长度上限被截断，内容可能不完整。请发送\"继续\"以接着输出。）";

    private static final String[] NORMAL_FINISH_REASONS = {"stop", "tool_calls", "function_call"};

    private final Chat chat;
    private final ChatRequest chatRequest;
    private final ChatCompletionCreateParams.Builder builder;

    private String lastFinishReason;
    private JSONArray toolHistory;
    private JSONArray images;
    private JSONArray cards;

    /**
     * @param chat
     * @param chatRequest
     * @param builder
     */
    public ChatExecutor(Chat chat, ChatRequest chatRequest, ChatCompletionCreateParams.Builder builder) {
        this.chat = chat;
        this.chatRequest = chatRequest;
        this.builder = builder;
    }

    /**
     * 执行并保存消息
     *
     * @return
     */
    public Message run() {
        ChatCompletion resp = createChat(builder.build(), chat.chatLogger(), chat.getAgent());
        accumulateUsage(resp);
        ChatCompletion.Choice choice = firstChoice(resp);
        ChatCompletionMessage ai = choice.message();
        lastFinishReason = finishReasonOf(choice);

        String[] reasoningAcc = {ReasoningExtractor.fromProps(ai._additionalProperties())};
        ai = executeToolCalls(ai, reasoningAcc);
        logFinishReasonIfAbnormal(lastFinishReason, chat.chatLogger());

        String reasoning = reasoningAcc[0];
        String content = ai.content().orElse("");
        // 无结构化思考字段时尝试 <think> 标签剥离
        if (StringUtils.isBlank(reasoning) && StringUtils.isNotBlank(content)) {
            FeedResult fr = splitThinkTags(content);
            reasoning = fr.getReasoning();
            content = StringUtils.defaultIfBlank(fr.getContent(), "");
        }

        content += roundsLimitNoticeIfNeed(ai) + truncatedNoticeIfNeed(ai);
        return chat.completionAfter(content, reasoning, chatRequest, toolHistory, images, cards);
    }

    /**
     * 执行并直接返回内容（不保存消息）
     *
     * @return
     */
    public String runContent() {
        ChatCompletion resp = createChat(builder.build(), chat.chatLogger(), chat.getAgent());
        accumulateUsage(resp);
        ChatCompletion.Choice choice = firstChoice(resp);
        ChatCompletionMessage ai = choice.message();
        lastFinishReason = finishReasonOf(choice);

        ai = executeToolCalls(ai, new String[1]);
        logFinishReasonIfAbnormal(lastFinishReason, chat.chatLogger());
        return ai.content().orElse("") + roundsLimitNoticeIfNeed(ai) + truncatedNoticeIfNeed(ai);
    }

    /**
     * 轮次耗尽仍有未完成工具调用时给出提示
     *
     * @param ai
     * @return
     */
    private static String roundsLimitNoticeIfNeed(ChatCompletionMessage ai) {
        if (ai.toolCalls().isPresent() && !ai.toolCalls().get().isEmpty()) {
            return ROUNDS_LIMIT_NOTICE;
        }
        return "";
    }

    /**
     * 输出被长度上限截断且无工具调用时给出提示，避免半截回答被当作完整回答
     *
     * @param ai
     * @return
     */
    private String truncatedNoticeIfNeed(ChatCompletionMessage ai) {
        if (ai.toolCalls().isPresent() && !ai.toolCalls().get().isEmpty()) return "";
        return isLengthTruncated(lastFinishReason) ? TRUNCATED_NOTICE : "";
    }

    /**
     * @param finishReason
     * @return
     */
    static boolean isLengthTruncated(String finishReason) {
        return "length".equalsIgnoreCase(finishReason);
    }

    /**
     * 取结束原因，统一转为字符串以免流式/非流式两处枚举类型不一致
     *
     * @param choice
     * @return
     */
    private static String finishReasonOf(ChatCompletion.Choice choice) {
        try {
            return choice.finishReason().asString();
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * 取首个候选，空响应时给出可读提示
     *
     * @param resp
     * @return
     */
    private static ChatCompletion.Choice firstChoice(ChatCompletion resp) {
        if (resp == null || resp.choices() == null || resp.choices().isEmpty()) {
            throw new AiBotException(Language.L("AI 服务未返回有效响应，请稍后重试"));
        }
        return resp.choices().get(0);
    }

    /**
     * 结束原因异常时记录（同时写入系统日志与会话日志），正常结束不记以免噪音
     *
     * @param finishReason
     * @param chatLogger 可为 null
     */
    static void logFinishReasonIfAbnormal(String finishReason, ChatLogger chatLogger) {
        if (StringUtils.isBlank(finishReason)) return;
        for (String normal : NORMAL_FINISH_REASONS) {
            if (normal.equalsIgnoreCase(finishReason)) return;
        }

        String msg = "Abnormal finish reason : " + finishReason;
        log.warn(msg);
        if (chatLogger != null) chatLogger.logEvent(msg);
    }

    /**
     * 执行工具调用循环
     *
     * @param ai
     * @param reasoningAcc
     * @return
     */
    private ChatCompletionMessage executeToolCalls(ChatCompletionMessage ai, String[] reasoningAcc) {
        List<ChatCompletionMessageToolCall> toolCalls = ai.toolCalls().orElse(null);
        int maxRounds = MAX_TOOL_ROUNDS;
        while (CollectionUtils.isNotEmpty(toolCalls) && maxRounds-- > 0) {
            logToolCall(chat.chatLogger(), MAX_TOOL_ROUNDS - maxRounds + 1, toolCallsText(toolCalls));

            ai.content().ifPresent(c -> {
                if (StringUtils.isNotBlank(c)) chat.chatLogger().log("ASSISTANT", c);
            });
            builder.addMessage(ai);

            List<String> results = executeAndAppend(builder, toolCalls, chat.chatLogger());
            toolHistory = recordToolHistory(toolHistory, ai.content().orElse(null), toolCalls, results);
            images = collectToolImages(images, results);
            cards = collectCards(toolCalls, results, cards);

            ChatCompletion resp = createChat(builder.build(), chat.chatLogger(), chat.getAgent());
            accumulateUsage(resp);
            ChatCompletion.Choice choice = firstChoice(resp);
            ai = choice.message();
            lastFinishReason = finishReasonOf(choice);

            String r = ReasoningExtractor.fromProps(ai._additionalProperties());
            if (StringUtils.isNotBlank(r)) {
                reasoningAcc[0] = StringUtils.isBlank(reasoningAcc[0]) ? r : reasoningAcc[0] + "\n" + r;
            }

            toolCalls = ai.toolCalls().orElse(null);
        }
        return ai;
    }

    /**
     * 执行工具调用并将结果加入请求上下文（流式/非流式共用）
     *
     * @param builder
     * @param toolCalls
     * @param chatLogger
     * @return 与 toolCalls 顺序对应的工具结果
     */
    static List<String> executeAndAppend(ChatCompletionCreateParams.Builder builder,
                                         List<ChatCompletionMessageToolCall> toolCalls, ChatLogger chatLogger) {
        return executeAndAppend(builder, toolCalls, chatLogger, null);
    }

    /**
     * 执行工具调用并将结果加入请求上下文（流式/非流式共用）
     *
     * @param builder
     * @param toolCalls
     * @param chatLogger
     * @param hintEcho
     * @return 与 toolCalls 顺序对应的工具结果
     */
    static List<String> executeAndAppend(ChatCompletionCreateParams.Builder builder,
                                         List<ChatCompletionMessageToolCall> toolCalls, ChatLogger chatLogger,
                                         Consumer<String> hintEcho) {
        List<String> results = new ArrayList<>();
        for (ChatCompletionMessageToolCall tc : toolCalls) {
            ChatCompletionMessageFunctionToolCall fn = tc.asFunction();

            if (hintEcho != null) hintEcho.accept(ToolDefs.userHint(fn.function().name()));

            // 工具执行期间可继续向 SSE 推送进度（如智能体协作的并行咨询状态）
            Consumer<String> prevEcho = AibotContextHolder.swapToolEcho(hintEcho);
            String toolResult;
            try {
                toolResult = ToolDefs.executeSafely(
                        fn.function().name(), fn.function().arguments(), chatLogger);
            } finally {
                AibotContextHolder.restoreToolEcho(prevEcho);
            }
            results.add(toolResult);

            builder.addMessage(ChatCompletionToolMessageParam.builder()
                    .toolCallId(fn.id())
                    .content(toolResult)
                    .build());
        }
        return results;
    }

    /**
     * 记录一轮工具调用与结果，供恢复会话时重建上下文（流式/非流式共用）
     *
     * @param toolHistory 可为 null
     * @param content 本轮助手正文（可为 null）
     * @param toolCalls
     * @param results 与 toolCalls 顺序对应的工具结果
     * @return
     */
    static JSONArray recordToolHistory(JSONArray toolHistory, String content,
                                        List<ChatCompletionMessageToolCall> toolCalls, List<String> results) {
        if (toolHistory == null) toolHistory = new JSONArray();

        JSONObject round = new JSONObject();
        if (StringUtils.isNotBlank(content)) round.put("content", content);

        JSONArray calls = new JSONArray();
        for (ChatCompletionMessageToolCall tc : toolCalls) {
            ChatCompletionMessageFunctionToolCall fn = tc.asFunction();
            calls.add(JSONUtils.toJSONObject(
                    new String[]{"id", "name", "arguments"},
                    new Object[]{fn.id(), fn.function().name(),
                            truncateToolHistory(fn.function().name(), fn.function().arguments())}));
        }
        round.put("calls", calls);

        JSONArray resultsJson = new JSONArray();
        for (int i = 0; i < toolCalls.size(); i++) {
            resultsJson.add(JSONUtils.toJSONObject(
                    new String[]{"id", "result"},
                    new Object[]{toolCalls.get(i).asFunction().id(),
                            truncateToolHistory(toolCalls.get(i).asFunction().function().name(), results.get(i))}));
        }
        round.put("results", resultsJson);

        toolHistory.add(round);
        return toolHistory;
    }

    /**
     * 超长内容截断
     *
     * @param toolName
     * @param s
     * @return
     */
    static String truncateToolHistory(String toolName, String s) {
        if (s == null || s.length() <= MAX_TOOL_HISTORY_CHARS) return s;
        log.warn("Tool history truncated : {} ({} -> {} chars)", toolName, s.length(), MAX_TOOL_HISTORY_CHARS);
        return s.substring(0, MAX_TOOL_HISTORY_CHARS) + "…（内容过长已截断）";
    }

    /**
     * 从工具结果中收集知识库图片，按 URL 去重。
     *
     * @param images
     * @param results
     * @return
     */
    static JSONArray collectToolImages(JSONArray images, List<String> results) {
        if (results == null || results.isEmpty()) return images;

        for (String result : results) {
            if (StringUtils.isBlank(result) || !result.contains("\"images\"")) continue;

            JSONArray found;
            try {
                found = JSON.parseObject(result).getJSONArray("images");
            } catch (Exception e) {
                continue;
            }
            if (found == null || found.isEmpty()) continue;

            if (images == null) images = new JSONArray();
            for (Object o : found) {
                if (!(o instanceof JSONObject)) continue;
                if (images.size() >= MAX_TOOL_IMAGES) return images;

                JSONObject image = (JSONObject) o;
                String key = image.getString("key");
                if (StringUtils.isBlank(key)) continue;

                boolean exists = false;
                for (Object added : images) {
                    if (key.equals(((JSONObject) added).getString("key"))) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) images.add(image);
            }
        }
        return images;
    }

    /**
     * 从工具调用结果中收集展示卡片（流式/非流式共用）
     *
     * @param toolCalls
     * @param results
     * @param cards
     * @return
     */
    static JSONArray collectCards(List<ChatCompletionMessageToolCall> toolCalls, List<String> results, JSONArray cards) {
        for (int i = 0; i < toolCalls.size(); i++) {
            String toolName = toolCalls.get(i).asFunction().function().name();
            String result = i < results.size() ? results.get(i) : null;

            JSONObject card = ToolArtifacts.buildCard(toolName, result);
            if (card == null) continue;
            if (cards == null) cards = new JSONArray();
            cards.add(card);
        }
        return cards;
    }

    /**
     * 记录工具调用轮次日志（流式/非流式共用）
     *
     * @param chatLogger
     * @param round
     * @param toolCallsText
     */
    static void logToolCall(ChatLogger chatLogger, int round, String toolCallsText) {
        chatLogger.logEvent(String.format("TOOL_CALL rounds %d/%d : %s", round, MAX_TOOL_ROUNDS, toolCallsText));
    }

    /**
     * 一次性 <think> 标签拆分（仅处理内容开头的标签）
     *
     * @param content
     * @return
     */
    static FeedResult splitThinkTags(String content) {
        ThinkTagParser parser = new ThinkTagParser();
        FeedResult fr = parser.feed(content);

        String dangling = parser.flushDangling();
        if (StringUtils.isNotBlank(dangling)) {
            String r = StringUtils.defaultString(fr.getReasoning()) + dangling;
            fr = new FeedResult(r, fr.getContent());
        }
        return fr;
    }

    /**
     * 采集响应中的 Token 用量（工具多轮每轮都计费，逐轮累加）
     *
     * @param resp
     */
    private void accumulateUsage(ChatCompletion resp) {
        resp.usage().ifPresent(u -> chat.addTokenUsage(u.totalTokens()));
    }

    /**
     * @param agent 可为 null（使用全局连接）
     * @return
     */
    static ChatCompletionService completions(AibotAgent agent) {
        return agent == null ? Config.getClient().chat().completions() : agent.client().chat().completions();
    }

    /**
     * 调用 API，失败时转储请求内容便于定位上游拒绝原因
     *
     * @param params
     * @param chatLogger 可为 null
     * @param agent 可为 null（使用全局连接）
     * @return
     */
    static ChatCompletion createChat(ChatCompletionCreateParams params, ChatLogger chatLogger, AibotAgent agent) {
        try {
            return completions(agent).create(params);
        } catch (OpenAIServiceException ex) {
            logError(ex, params, chatLogger);
            throw ex;
        }
    }

    /**
     * 调用流式 API，失败时转储请求内容便于定位上游拒绝原因
     *
     * @param params
     * @param chatLogger 可为 null
     * @param agent 可为 null（使用全局连接）
     * @return
     */
    static StreamResponse<ChatCompletionChunk> createChatStreaming(ChatCompletionCreateParams params, ChatLogger chatLogger, AibotAgent agent) {
        try {
            return completions(agent).createStreaming(params);
        } catch (OpenAIServiceException ex) {
            logError(ex, params, chatLogger);
            throw ex;
        }
    }

    /**
     * 记录 API 错误及请求转储（同时写入系统日志与会话日志）
     *
     * @param ex
     * @param params
     * @param chatLogger 可为 null
     */
    private static void logError(OpenAIServiceException ex, ChatCompletionCreateParams params, ChatLogger chatLogger) {
        String requestJson = paramsToJson(params);
        log.error("Chat API error : {}\nREQUEST\n{}", CommonsUtils.getRootMessage(ex), requestJson);
        if (chatLogger != null) {
            chatLogger.log("ERROR", "Chat API error : " + CommonsUtils.getRootMessage(ex) + "\n\n```json\n" + requestJson + "\n```");
        }
    }

    /**
     * @param params
     * @return
     */
    static String paramsToJson(ChatCompletionCreateParams params) {
        try {
            return new ObjectMapper().writeValueAsString(params);
        } catch (Exception ex) {
            return "(unserializable: " + CommonsUtils.getRootMessage(ex) + ")";
        }
    }

    /**
     * @param calls
     * @return
     */
    @SuppressWarnings("unchecked")
    public static String toolCallsText(Object calls) {
        if (calls instanceof List) {
            List<String> texts = new ArrayList<>();
            for (ChatCompletionMessageToolCall tc : (List<ChatCompletionMessageToolCall>) calls) {
                ChatCompletionMessageFunctionToolCall.Function fn = tc.asFunction().function();
                texts.add(fn.name());
            }
            return String.join(", ", texts);
        }

        if (calls instanceof Map) {
            List<String> texts = new ArrayList<>();
            for (String[] entry : ((Map<Integer, String[]>) calls).values()) {
                texts.add(StringUtils.defaultString(entry[1]));
            }
            return String.join(", ", texts);
        }

        return calls.toString();
    }
}
