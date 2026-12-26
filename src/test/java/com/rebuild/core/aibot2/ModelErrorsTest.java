package com.rebuild.core.aibot2;

import com.openai.core.JsonMissing;
import com.openai.core.JsonValue;
import com.openai.core.http.Headers;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.rebuild.core.ApplicationTest;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelErrorsTest extends ApplicationTest {

    @Test
    void userMessage() {
        assertEquals("AI 服务当前请求过多，请稍后重试",
                ModelErrors.userMessage(serviceException(429, "rate_limit_exceeded", "requests", "Rate limit reached")));
        assertEquals("AI 服务用量已超出限额，请联系管理员",
                ModelErrors.userMessage(serviceException(429, "insufficient_quota", null, "You exceeded your current quota")));
        assertEquals("AI 服务鉴权失败，请联系管理员检查服务配置",
                ModelErrors.userMessage(serviceException(401, null, null, "Invalid API key")));
        assertEquals("AI 服务鉴权失败，请联系管理员检查服务配置",
                ModelErrors.userMessage(serviceException(403, null, null, "Forbidden")));
        assertEquals("AI 服务地址或模型配置有误，请联系管理员检查",
                ModelErrors.userMessage(serviceException(404, null, null, "Not Found")));
        assertEquals("AI 服务地址或模型配置有误，请联系管理员检查",
                ModelErrors.userMessage(serviceException(400, "model_not_found", null, "The model does not exist")));
        assertEquals("对话内容超出模型可处理长度，请简化问题或新开会话后重试",
                ModelErrors.userMessage(serviceException(400, "context_length_exceeded", null, "This model's maximum context length is 8192 tokens")));
        assertEquals("请求未被 AI 服务接受，请调整问题后重试",
                ModelErrors.userMessage(serviceException(400, "invalid_request_error", null, "Invalid parameter")));
        assertEquals("AI 服务暂时不可用，请稍后重试",
                ModelErrors.userMessage(serviceException(503, null, null, "Service Unavailable")));
        assertEquals("无法连接 AI 服务，请检查网络后重试",
                ModelErrors.userMessage(new OpenAIIoException("timeout")));
        assertEquals("会话正在处理中，请稍后再试",
                ModelErrors.userMessage(new AiBotException("会话正在处理中，请稍后再试")));
        assertEquals("请求处理失败，请稍后重试",
                ModelErrors.userMessage(new RuntimeException("boom")));
    }

    @Test
    void logDetail() {
        assertEquals("HTTP 429 code=rate_limit_exceeded type=requests Too many requests",
                ModelErrors.logDetail(serviceException(429, "rate_limit_exceeded", "requests", "Too many requests")));
        assertEquals("timeout", ModelErrors.logDetail(new OpenAIIoException("timeout")));
    }

    private static OpenAIServiceException serviceException(int status, String code, String type, String message) {
        return new OpenAIServiceException(message, null) {
            @Override
            public int statusCode() {
                return status;
            }

            @Override
            public Headers headers() {
                return Headers.builder().build();
            }

            @Override
            public JsonValue body() {
                return JsonMissing.of();
            }

            @Override
            public Optional<String> code() {
                return Optional.ofNullable(code);
            }

            @Override
            public Optional<String> param() {
                return Optional.empty();
            }

            @Override
            public Optional<String> type() {
                return Optional.ofNullable(type);
            }
        };
    }
}
