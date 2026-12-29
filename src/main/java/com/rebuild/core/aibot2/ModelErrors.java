/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIRetryableException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.SseException;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 模型调用异常归一化：面向用户输出可理解文案，原始细节仅用于日志
 *
 * @author devezhao
 * @since 2026/12
 */
public final class ModelErrors {

    private ModelErrors() {}

    /**
     * 面向用户的友好错误文案
     *
     * @param ex
     * @return
     */
    public static String userMessage(Throwable ex) {
        if (ex == null) return Language.L("请求处理失败，请稍后重试");

        // 外层已是本地化业务异常（如会话占用、配置缺失）时直接沿用
        if (ex instanceof AiBotException) {
            String msg = StringUtils.trimToNull(ex.getMessage());
            if (msg != null) return msg;
        }

        List<Throwable> chain = ExceptionUtils.getThrowableList(ex);

        for (Throwable th : chain) {
            if (th instanceof SseException) return Language.L("AI 服务响应中断，请稍后重试");
        }

        for (Throwable th : chain) {
            if (th instanceof OpenAIServiceException) return mapServiceError((OpenAIServiceException) th);
        }

        for (Throwable th : chain) {
            if (th instanceof OpenAIIoException || th instanceof OpenAIRetryableException
                    || th instanceof SocketTimeoutException || th instanceof ConnectException
                    || th instanceof UnknownHostException) {
                return Language.L("无法连接 AI 服务，请检查网络后重试");
            }
        }

        for (Throwable th : chain) {
            if (th instanceof AiBotException) {
                String msg = StringUtils.trimToNull(th.getMessage());
                if (msg != null) return msg;
            }
        }

        return Language.L("请求处理失败，请稍后重试");
    }

    /**
     * 供日志使用的原始错误细节
     *
     * @param ex
     * @return
     */
    public static String logDetail(Throwable ex) {
        if (ex == null) return "";

        for (Throwable th : ExceptionUtils.getThrowableList(ex)) {
            if (th instanceof OpenAIServiceException) {
                OpenAIServiceException se = (OpenAIServiceException) th;
                StringBuilder sb = new StringBuilder("HTTP ").append(se.statusCode());
                safeField(se::code).ifPresent(v -> sb.append(" code=").append(v));
                safeField(se::type).ifPresent(v -> sb.append(" type=").append(v));
                String msg = StringUtils.trimToNull(se.getMessage());
                if (msg != null) sb.append(" ").append(msg);
                return sb.toString();
            }
        }
        return CommonsUtils.getRootMessage(ex);
    }

    /**
     * @param ex
     * @return
     */
    private static String mapServiceError(OpenAIServiceException ex) {
        int status = ex.statusCode();
        String detail = detailText(ex);

        if (status == 401 || status == 403) {
            return Language.L("AI 服务鉴权失败，请联系管理员检查服务配置");
        }
        if (status == 429) {
            if (containsAny(detail, "insufficient_quota", "quota", "exceeded your current quota")) {
                return Language.L("AI 服务用量已超出限额，请联系管理员检查服务配置");
            }
            return Language.L("AI 服务当前请求过多，请稍后重试");
        }
        if (status == 404 || isModelMissing(status, detail)) {
            return Language.L("AI 服务地址或模型配置有误，请联系管理员检查服务配置");
        }
        if (status == 400 || status == 413 || status == 422) {
            if (isToolUnsupported(status, detail)) {
                return Language.L("AI 服务未开启工具调用功能，请联系管理员检查服务配置");
            }
            if (containsAny(detail, "context_length_exceeded", "context length", "context window",
                    "maximum context", "too many tokens", "token limit", "input length", "reduce the length",
                    "上下文长度", "上下文超", "输入过长")) {
                return Language.L("对话内容超出模型上下文长度，请简化问题或新开会话后重试");
            }
            return Language.L("请求未被 AI 服务接受，请调整问题后重试");
        }
        if (status >= 500) {
            return Language.L("AI 服务暂时不可用，请稍后重试");
        }
        return Language.L("AI 服务请求失败，请稍后重试");
    }

    /**
     * @param status
     * @param detail
     * @return
     */
    private static boolean isToolUnsupported(int status, String detail) {
        if (status != 400 && status != 404 && status != 422) return false;
        return containsAny(detail,
                "--enable-auto-tool-choice", "--tool-call-parser", "tool choice requires",
                "tools are not supported", "does not support tools", "does not support tool",
                "tool calling is not supported", "function calling is not supported",
                "不支持工具");
    }

    /**
     * @param status
     * @param detail
     * @return
     */
    private static boolean isModelMissing(int status, String detail) {
        if (status != 400 && status != 404 && status != 422) return false;
        if (containsAny(detail, "model_not_found", "model not found", "模型不存在", "模型不可用")) return true;
        return detail.contains("model") && containsAny(detail, "not found", "does not exist");
    }

    /**
     * @param ex
     * @return
     */
    private static String detailText(OpenAIServiceException ex) {
        StringBuilder sb = new StringBuilder();
        String msg = ex.getMessage();
        if (msg != null) sb.append(msg);
        safeField(ex::code).ifPresent(v -> sb.append(' ').append(v));
        safeField(ex::type).ifPresent(v -> sb.append(' ').append(v));
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * SDK 错误字段类型不符（如数字型 code）或缺失时访问器会抛 OpenAIInvalidDataException，这里统一兜底
     *
     * @param getter
     * @return
     */
    private static Optional<String> safeField(Supplier<Optional<String>> getter) {
        try {
            Optional<String> v = getter.get();
            return v == null ? Optional.empty() : v;
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    /**
     * @param s
     * @param keys
     * @return
     */
    private static boolean containsAny(String s, String... keys) {
        for (String key : keys) {
            if (s.contains(key)) return true;
        }
        return false;
    }
}
