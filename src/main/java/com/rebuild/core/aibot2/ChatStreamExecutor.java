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
import com.openai.models.chat.completions.ChatCompletionContentPart;
import com.openai.models.chat.completions.ChatCompletionContentPartText;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall;
import com.openai.models.chat.completions.ChatCompletionMessageToolCall;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.services.blocking.chat.ChatCompletionService;
import com.rebuild.core.aibot2.ReasoningExtractor.FeedResult;
import com.rebuild.core.aibot2.ReasoningExtractor.ThinkTagParser;
import com.rebuild.core.aibot2.tool.ToolDefs;
import com.rebuild.core.aibot2.vector.FileData;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 模型交互执行器（流式 SSE 推送 / 无界面两种模式，含工具调用循环与思考内容提取）
 *
 * @author Zixin
 * @since 2026/8/18
 */
@Slf4j
public class ChatStreamExecutor {

    static final int MAX_TOOL_ROUNDS = 30;
    static final int MAX_TOOL_HISTORY_CHARS = 65535;
    static final int MAX_TOOL_IMAGES = 3;
    static final int MAX_TOOL_SOURCES = 10;
    static final String ROUNDS_LIMIT_NOTICE = "\n\n（本次对话的工具调用轮次已达上限，任务可能未完成。请发送\"继续\"以完成剩余步骤。）";
    static final String TRUNCATED_NOTICE = "\n\n（本次回答因达到长度上限被截断，内容可能不完整。请发送\"继续\"以接着输出。）";

    private static final String[] NORMAL_FINISH_REASONS = {"stop", "tool_calls", "function_call"};

    // 思考内容推送上限。退化模型的思考可能极长且大量重复，超出后仅落库不再推送
    static final int MAX_REASONING_ECHO_CHARS = 65535;
    // 静默阶段（如生成大段工具入参）定期推送进度，避免前端空闲超时与代理断连
    static final long PROGRESS_ECHO_INTERVAL = 3000L;

    private final Chat chat;
    private final ChatRequest chatRequest;
    private final ChatCompletionCreateParams.Builder builder;

    // 跨轮次状态
    private final StringBuilder fullReasoning = new StringBuilder();
    // 跨轮次正文，与前端累加展示的内容一致，落库时取此值
    private final StringBuilder fullContentAll = new StringBuilder();
    // 本轮回答的工具调用与结果，落库时随最终消息持久化
    private final JSONArray toolHistory = new JSONArray();
    // 同一会话内按需加载的工具，跨轮次保留
    private final Set<String> loadedTools = new LinkedHashSet<>();
    private JSONArray images;
    private JSONArray sources;
    private ThinkTagParser thinkParser = new ThinkTagParser();
    private boolean reasoningFound;
    private boolean reasoningEchoStopped;

    // 单轮次状态
    private final StringBuilder fullContent = new StringBuilder();
    private final Map<Integer, String[]> toolCallAccumulator = new LinkedHashMap<>();
    private boolean interrupted;
    private boolean clientGone;
    private long lastEchoAt;
    private String finishReason;

    // 无界面模式：不推送 SSE，仅消费流并返回最终消息（供非流式调用路径复用）
    private boolean headless;
    private Message finalMessage;

    private PrintWriter writer;

    /**
     * @param chat
     * @param chatRequest
     * @param builder
     */
    public ChatStreamExecutor(Chat chat, ChatRequest chatRequest, ChatCompletionCreateParams.Builder builder) {
        this.chat = chat;
        this.chatRequest = chatRequest;
        this.builder = builder;

        // 同一会话内已加载/使用过的按需工具持续有效
        this.loadedTools.addAll(loadedToolsFromHistory(chat));
        if (!loadedTools.isEmpty()) {
            builder.tools(ToolDefs.tools(chat.getAgent(), loadedTools));
        }
    }

    /**
     * 执行流式输出
     *
     * @param httpResp
     */
    public void execute(HttpServletResponse httpResp) {
        // 清除残留中断标志，防止上一条消息的中断误伤本条
        StreamEcho.clearInterrupt(chatRequest.getChatid());

        try {
            this.writer = httpResp.getWriter();
        } catch (IOException e) {
            throw new AiBotException("ERROR IN GETWRITER", e);
        }

        httpResp.setContentType(org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE);
        httpResp.setCharacterEncoding("UTF-8");
        httpResp.setHeader("Cache-Control", "no-cache");
        httpResp.setHeader("Connection", "keep-alive");

        // 先回传 chatid 供前端使用（如中断）
        StreamEcho.echo(chat.getChatid().toLiteral(), writer, "_chatid");

        builder.streamOptions(ChatCompletionStreamOptions.builder()
                .includeUsage(true)
                .build());

        runRound(MAX_TOOL_ROUNDS);
    }

    /**
     * 无界面执行：走流式接口消费响应，但不推送 SSE，返回最终消息
     *
     * @return
     */
    public Message runHeadless() {
        headless = true;
        clientGone = true;
        builder.streamOptions(ChatCompletionStreamOptions.builder()
                .includeUsage(true)
                .build());
        runRound(MAX_TOOL_ROUNDS);
        return finalMessage;
    }

    private boolean isInterrupted() {
        if (headless || chatRequest == null) return false;
        return StreamEcho.isInterrupted(chatRequest.getChatid());
    }

    /**
     * 执行单轮模型交互，有工具调用时递归下一轮
     *
     * @param maxRounds
     */
    private void runRound(int maxRounds) {
        fullContent.setLength(0);
        toolCallAccumulator.clear();
        interrupted = false;
        finishReason = null;
        reasoningFound = false;
        thinkParser = new ThinkTagParser();
        lastEchoAt = System.currentTimeMillis();

        // API 调用前检查中断标志
        if (isInterrupted()) {
            interrupted = true;
            this.finish(maxRounds);
            return;
        }

        try (StreamResponse<ChatCompletionChunk> resp = createChatStreaming(builder.build(), chatLogger(), chat.getAgent())) {
            try {
                resp.stream().forEach(chunk -> {
                    chunk.choices().forEach(choice -> {
                        // 思考内容：结构化字段优先，其次 <think> 标签剥离
                        String reasoningDelta = ReasoningExtractor.fromProps(choice.delta()._additionalProperties());
                        if (StringUtils.isNotBlank(reasoningDelta)) {
                            reasoningFound = true;
                            echoReasoning(reasoningDelta);
                        }

                        String content = choice.delta().content().orElse("");
                        if (StringUtils.isNotEmpty(content) && !reasoningFound) {
                            FeedResult fr = thinkParser.feed(content);
                            if (StringUtils.isNotBlank(fr.getReasoning())) {
                                echoReasoning(fr.getReasoning());
                            }
                            content = fr.getContent();
                        }

                        // 换行/空白 delta 必须保留，否则流式累加与落库内容会丢失段落与列表的换行
                        if (StringUtils.isNotEmpty(content)) {
                            echoText(content);
                            fullContent.append(content);
                            fullContentAll.append(content);
                        }

                        choice.delta().toolCalls().ifPresent(toolCalls -> {
                            for (ChatCompletionChunk.Choice.Delta.ToolCall tc : toolCalls) {
                                accumulateToolCall(tc);
                            }
                        });

                        choice.finishReason().ifPresent(fr -> finishReason = fr.asString());
                    });

                    chunk.usage().ifPresent(u -> chat.addTokenUsage(u.totalTokens()));

                    maybeEchoProgress();

                    if (isInterrupted()) {
                        chatLogger().logEvent("Chat interrupted");
                        interrupted = true;
                        resp.close();
                    }
                });

            } catch (Exception e) {
                if (!interrupted && (headless || !clientGone)) throw e;
                chatLogger().logEvent("Stream closed (interrupt or client disconnect)");
            }

            logFinishReasonIfAbnormal(finishReason, chatLogger());

            if (interrupted || toolCallAccumulator.isEmpty() || maxRounds <= 0) {
                this.finish(maxRounds);
                return;
            }

            logToolCall(chatLogger(), MAX_TOOL_ROUNDS - maxRounds + 1, toolCallsText(toolCallAccumulator));
            if (fullContent.length() > 0) {
                chatLogger().log("ASSISTANT", fullContent.toString());
            }

            if (!this.appendToolMessages()) {
                this.finish(maxRounds);
                return;
            }
            this.echoTool("");
            this.runRound(maxRounds - 1);
        }
    }

    /**
     * 结束流式输出并保存消息
     *
     * @param maxRounds
     */
    private void finish(int maxRounds) {
        String dangling = thinkParser.flushDangling();
        if (StringUtils.isNotBlank(dangling)) echoReasoning(dangling);

        String content = headless ? fullContent.toString() : fullContentAll.toString();

        if (!interrupted && maxRounds <= 0 && !toolCallAccumulator.isEmpty()) {
            echoText(ROUNDS_LIMIT_NOTICE);
            content += ROUNDS_LIMIT_NOTICE;
        } else if (!interrupted && toolCallAccumulator.isEmpty() && isLengthTruncated(finishReason)) {
            echoText(TRUNCATED_NOTICE);
            content += TRUNCATED_NOTICE;
        }

        echoImages();
        echoSources();

        boolean noReply = StringUtils.isBlank(content)
                && fullReasoning.length() == 0
                && toolHistory.isEmpty()
                && (images == null || images.isEmpty());
        if (noReply && !interrupted && (headless || !clientGone)) {
            throw new AiBotException(Language.L("AI 服务未返回有效响应，请稍后重试"));
        }

        finalMessage = chat.completionAfter(content,
                fullReasoning.length() > 0 ? fullReasoning.toString() : null, chatRequest,
                toolHistory.isEmpty() ? null : toolHistory,
                images == null || images.isEmpty() ? null : images,
                sources == null || sources.isEmpty() ? null : sources);
    }

    private void echoImages() {
        if (images == null || images.isEmpty() || clientGone || writer == null) return;
        try {
            StreamEcho.echo(images.toJSONString(), writer, "_images");
        } catch (Exception e) {
            clientGone = true;
        }
    }

    private void echoSources() {
        if (sources == null || sources.isEmpty() || clientGone || writer == null) return;
        try {
            StreamEcho.echo(sources.toJSONString(), writer, "_sources");
        } catch (Exception e) {
            clientGone = true;
        }
    }

    /**
     * 组装本轮工具调用并加入请求上下文
     *
     * @return
     */
    private boolean appendToolMessages() {
        List<ChatCompletionMessageToolCall> assembledToolCalls = new ArrayList<>();
        for (String[] entry : toolCallAccumulator.values()) {
            if (StringUtils.isBlank(entry[1])) {
                String msg = "Malformed tool call dropped : " + Arrays.toString(entry);
                log.warn(msg);
                chatLogger().logEvent(msg);
                continue;
            }

            String toolCallId = StringUtils.isBlank(entry[0])
                    ? "call_" + CommonsUtils.randomHex(true)
                    : entry[0];

            ChatCompletionMessageFunctionToolCall fn = ChatCompletionMessageFunctionToolCall.builder()
                    .id(toolCallId)
                    .function(ChatCompletionMessageFunctionToolCall.Function.builder()
                            .name(entry[1])
                            .arguments(entry[2] == null ? "" : entry[2])
                            .build())
                    .build();
            assembledToolCalls.add(ChatCompletionMessageToolCall.ofFunction(fn));
        }

        if (assembledToolCalls.isEmpty()) return false;

        ChatCompletionMessage assistantMsg = ChatCompletionMessage.builder()
                .content(fullContent.length() > 0 ? fullContent.toString() : null)
                .refusal((String) null)
                .toolCalls(assembledToolCalls)
                .build();
        builder.addMessage(assistantMsg);

        int loadedBefore = loadedTools.size();
        // 直接调用按需工具时自动补记为已加载，后续轮次正常下发定义
        for (ChatCompletionMessageToolCall tc : assembledToolCalls) {
            String toolName = tc.asFunction().function().name();
            if (ToolDefs.isOnDemandTool(toolName)) loadedTools.add(toolName);
        }
        List<String> results = executeAndAppend(builder, assembledToolCalls, chatLogger(), this::echoTool, loadedTools);
        if (loadedTools.size() > loadedBefore) {
            builder.tools(ToolDefs.tools(chat.getAgent(), loadedTools));
            chatLogger().logEvent("Tools loaded : " + String.join(", ", loadedTools));
        }
        recordToolHistory(toolHistory, fullContent.toString(), assembledToolCalls, results);
        images = collectToolImages(images, results);
        sources = collectToolSources(sources, results);
        appendToolImageParts(results);
        return true;
    }

    /**
     * 工具读取到的图片直接以多模态图片形式追加给主模型（仅主模型支持原生视觉时）
     *
     * @param results
     */
    private void appendToolImageParts(List<String> results) {
        AibotAgent agent = chat.getAgent();
        if (results == null || results.isEmpty() || agent == null || !agent.visionNative()) return;

        List<ChatCompletionContentPart> parts = new ArrayList<>();
        for (String result : results) {
            if (StringUtils.isBlank(result) || !result.contains("\"images\"")) continue;

            JSONArray found;
            try {
                found = JSON.parseObject(result).getJSONArray("images");
            } catch (Exception e) {
                continue;
            }
            if (found == null) continue;

            for (Object o : found) {
                if (!(o instanceof JSONObject)) continue;
                if (parts.size() >= MAX_TOOL_IMAGES) break;

                String fileKey = ((JSONObject) o).getString("fileKey");
                if (StringUtils.isBlank(fileKey)) continue;

                ChatCompletionContentPart part = new FileData(fileKey).toImagePart();
                if (part != null) parts.add(part);
            }
        }
        if (parts.isEmpty()) return;

        List<ChatCompletionContentPart> msgParts = new ArrayList<>();
        msgParts.add(ChatCompletionContentPart.ofText(ChatCompletionContentPartText.builder()
                .text("（以下为工具读取到的图片，请直接查看图片内容继续处理）").build()));
        msgParts.addAll(parts);
        builder.addUserMessageOfArrayOfContentParts(msgParts);
        chatLogger().logEvent("Tool image parts appended : " + parts.size());
    }

    /**
     * 累积流式工具调用片段
     *
     * @param tc
     */
    private void accumulateToolCall(ChatCompletionChunk.Choice.Delta.ToolCall tc) {
        int idx = (int) tc.index();
        String[] entry = toolCallAccumulator.computeIfAbsent(idx, k -> new String[3]);
        tc.id().ifPresent(id -> entry[0] = id);
        tc.function().ifPresent(fn -> {
            fn.name().ifPresent(name -> {
                if (StringUtils.isNotBlank(name)) entry[1] = name;
            });
            fn.arguments().ifPresent(args -> entry[2] = entry[2] == null ? args : entry[2] + args);
        });
    }

    /**
     * 推送思考内容（客户端断开或超出推送上限后仅累积）
     *
     * @param reasoningDelta
     */
    private void echoReasoning(String reasoningDelta) {
        fullReasoning.append(reasoningDelta);

        if (chat.getAgent() != null && chat.getAgent().isHideReasoning()) return;
        if (reasoningEchoStopped || clientGone) return;
        if (fullReasoning.length() > MAX_REASONING_ECHO_CHARS) {
            reasoningEchoStopped = true;
            chatLogger().logEvent("Reasoning echo stopped (over " + MAX_REASONING_ECHO_CHARS + " chars)");
            return;
        }

        lastEchoAt = System.currentTimeMillis();
        try {
            StreamEcho.echo(reasoningDelta, writer, "_reasoning");
        } catch (Exception e) {
            clientGone = true;
        }
        if (!clientGone && writer.checkError()) {
            clientGone = true;
        }
        if (clientGone) {
            chatLogger().logEvent("Client disconnected, continuing stream");
        }
    }

    /**
     * 推送正文内容（客户端断开后仅累积）
     *
     * @param content
     */
    private void echoText(String content) {
        if (clientGone) return;

        lastEchoAt = System.currentTimeMillis();
        try {
            StreamEcho.text(content, writer);
        } catch (Exception e) {
            clientGone = true;
        }
        if (!clientGone && writer.checkError()) {
            clientGone = true;
        }
        if (clientGone) {
            chatLogger().logEvent("Client disconnected, continuing stream");
        }
    }

    /**
     * 推送工具执行进度（客户端断开后忽略）
     *
     * @param hint
     */
    private void echoTool(String hint) {
        if (clientGone) return;

        lastEchoAt = System.currentTimeMillis();
        try {
            StreamEcho.echo(hint, writer, "_tool");
        } catch (Exception e) {
            clientGone = true;
        }
        if (!clientGone && writer.checkError()) {
            clientGone = true;
        }
        if (clientGone) {
            chatLogger().logEvent("Client disconnected, continuing stream");
        }
    }

    /**
     * 长时间无输出时推送进度提示（如模型正在生成大段工具入参或隐藏思考过程）
     */
    private void maybeEchoProgress() {
        if (clientGone || writer == null) return;
        if (System.currentTimeMillis() - lastEchoAt < PROGRESS_ECHO_INTERVAL) return;

        String toolName = null;
        for (String[] entry : toolCallAccumulator.values()) {
            if (StringUtils.isNotBlank(entry[1])) toolName = entry[1];
        }
        echoTool(StringUtils.isNotBlank(toolName) ? ToolDefs.userHint(toolName) : "正在思考…");
    }

    /**
     * @return
     */
    private ChatLogger chatLogger() {
        return chat.chatLogger();
    }

    /**
     * @param finishReason
     * @return
     */
    static boolean isLengthTruncated(String finishReason) {
        return "length".equalsIgnoreCase(finishReason);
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
     * 执行工具调用并将结果加入请求上下文
     *
     * @param builder
     * @param toolCalls
     * @param chatLogger
     * @param hintEcho
     * @param loadedTools 按需加载工具集合
     * @return 与 toolCalls 顺序对应的工具结果
     */
    static List<String> executeAndAppend(ChatCompletionCreateParams.Builder builder,
                                         List<ChatCompletionMessageToolCall> toolCalls, ChatLogger chatLogger,
                                         Consumer<String> hintEcho, Set<String> loadedTools) {
        List<String> results = new ArrayList<>();
        for (ChatCompletionMessageToolCall tc : toolCalls) {
            ChatCompletionMessageFunctionToolCall fn = tc.asFunction();
            String toolName = fn.function().name();

            if (hintEcho != null) hintEcho.accept(ToolDefs.userHint(toolName));

            // 工具执行期间可继续向 SSE 推送进度（如智能体协作的并行咨询状态）
            Consumer<String> prevEcho = AibotContextHolder.swapToolEcho(hintEcho);
            String toolResult;
            try {
                toolResult = ToolDefs.executeSafely(toolName, fn.function().arguments(), chatLogger);
            } finally {
                AibotContextHolder.restoreToolEcho(prevEcho);
            }
            if (ToolDefs.TOOL_LOAD_TOOLS.equals(toolName)) {
                collectLoadedTools(loadedTools, toolResult);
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
     * 从 LoadTools 结果中收集已加载工具名
     *
     * @param loadedTools
     * @param toolResult
     */
    private static void collectLoadedTools(Set<String> loadedTools, String toolResult) {
        if (StringUtils.isBlank(toolResult)) return;

        JSONArray loaded;
        try {
            JSONObject result = JSON.parseObject(toolResult);
            loaded = result == null ? null : result.getJSONArray("loaded");
        } catch (Exception e) {
            return;
        }
        if (loaded == null) return;

        for (Object o : loaded) {
            if (o instanceof String && StringUtils.isNotBlank((String) o)) loadedTools.add((String) o);
        }
    }

    /**
     * 从会话历史恢复已加载的按需工具（LoadTools 加载结果或直接调用过的按需工具）
     *
     * @param chat
     * @return
     */
    private static Set<String> loadedToolsFromHistory(Chat chat) {
        Set<String> loaded = new LinkedHashSet<>();
        if (chat == null) return loaded;

        for (Message msg : chat.getMessages()) {
            JSONArray history = msg.getToolHistory();
            if (history == null) continue;
            for (Object ro : history) {
                if (!(ro instanceof JSONObject)) continue;
                JSONObject round = (JSONObject) ro;
                JSONArray calls = round.getJSONArray("calls");
                if (calls == null) continue;

                JSONArray results = round.getJSONArray("results");
                for (Object co : calls) {
                    if (!(co instanceof JSONObject)) continue;
                    JSONObject call = (JSONObject) co;
                    String name = call.getString("name");
                    if (ToolDefs.TOOL_LOAD_TOOLS.equals(name)) {
                        collectLoadedTools(loaded, resultOf(results, call.getString("id")));
                    } else if (ToolDefs.isOnDemandTool(name)) {
                        loaded.add(name);
                    }
                }
            }
        }
        return loaded;
    }

    private static String resultOf(JSONArray results, String callId) {
        if (results == null || callId == null) return null;
        for (Object ro : results) {
            if (ro instanceof JSONObject && callId.equals(((JSONObject) ro).getString("id"))) {
                return ((JSONObject) ro).getString("result");
            }
        }
        return null;
    }

    /**
     * 记录一轮工具调用与结果，供恢复会话时重建上下文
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
     * 从知识库工具结果中收集引用的来源（知识库、原始文档与页码），去重并限制数量。
     *
     * @param sources
     * @param results
     * @return
     */
    static JSONArray collectToolSources(JSONArray sources, List<String> results) {
        if (results == null || results.isEmpty()) return sources;

        for (String result : results) {
            if (StringUtils.isBlank(result) || !result.contains("\"knowledgeName\"")) continue;

            JSONObject data;
            try {
                data = JSON.parseObject(result);
            } catch (Exception e) {
                continue;
            }
            if (data == null) continue;

            JSONArray pages = data.getJSONArray("results");
            if (pages != null) {
                for (Object o : pages) {
                    if (o instanceof JSONObject) sources = addToolSource(sources, (JSONObject) o);
                }
            } else {
                sources = addToolSource(sources, data);
            }
        }
        return sources;
    }

    private static JSONArray addToolSource(JSONArray sources, JSONObject page) {
        String knowledgeName = page.getString("knowledgeName");
        String title = page.getString("title");
        String document = page.getString("sourceFile");
        if (StringUtils.isBlank(knowledgeName) || StringUtils.isBlank(title)) return sources;

        if (sources == null) sources = new JSONArray();
        JSONArray pages = page.getJSONArray("sourcePages");
        for (Object o : sources) {
            if (!(o instanceof JSONObject)) continue;
            JSONObject existed = (JSONObject) o;
            if (!knowledgeName.equals(existed.getString("knowledgeName"))) continue;

            boolean sameDocument = StringUtils.isNotBlank(document)
                    && document.equals(existed.getString("document"));
            boolean sameTitle = StringUtils.isBlank(document)
                    && title.equals(existed.getString("title"));
            if (!sameDocument && !sameTitle) continue;

            if (sameDocument) mergeSourcePages(existed, pages);
            return sources;
        }
        if (sources.size() >= MAX_TOOL_SOURCES) return sources;

        JSONObject source = new JSONObject();
        source.put("knowledgeName", knowledgeName);
        source.put("title", title);
        if (StringUtils.isNotBlank(document)) source.put("document", document);
        if (pages != null && !pages.isEmpty()) source.put("pages", pages);
        sources.add(source);
        return sources;
    }

    private static void mergeSourcePages(JSONObject source, JSONArray pages) {
        if (pages == null || pages.isEmpty()) return;

        JSONArray existed = source.getJSONArray("pages");
        if (existed == null) existed = new JSONArray();
        for (Object page : pages) {
            if (page == null) continue;
            boolean found = false;
            for (Object added : existed) {
                if (String.valueOf(added).equals(String.valueOf(page))) {
                    found = true;
                    break;
                }
            }
            if (!found) existed.add(page);
        }
        source.put("pages", existed);
    }

    /**
     * 记录工具调用轮次日志
     *
     * @param chatLogger
     * @param round
     * @param toolCallsText
     */
    static void logToolCall(ChatLogger chatLogger, int round, String toolCallsText) {
        chatLogger.logEvent(String.format("TOOL_CALL rounds %d/%d : %s", round, MAX_TOOL_ROUNDS, toolCallsText));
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
