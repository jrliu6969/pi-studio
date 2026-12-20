package com.jrl.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

/**
 * AiErrorResolver 纯单元测试：不依赖 Spring 容器、真实 Key 或网络。
 * 覆盖 HTTP 码 / 百炼业务码 / 关键字 / 根因提取 / 永久性判定。
 */
class AiErrorResolverTest {

    private AiErrorResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new AiErrorResolver();
    }

    @Test
    @DisplayName("模型未装配/缺 Key/InvalidApiKey -> 统一提示指向 .env 配置")
    void missingKeyUnifiedHint() {
        Throwable noBean = new IllegalStateException("No bean named 'dashscopeChatModel' available");
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, resolver.resolve(noBean));
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, AiErrorResolver.resolveMessage(noBean));
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, AiErrorResolver.describeStreamFailure(noBean));

        Throwable unwired = new RuntimeException("当前供应商 dashscope 的聊天模型未装配（Bean: dashscopeChatModel），请检查对应配置");
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, resolver.resolve(unwired));
        assertTrue(AiErrorResolver.isMissingModelKey(unwired));

        Throwable invalidKey = new RuntimeException("HTTP 401 {\"code\":\"InvalidApiKey\",\"message\":\"bad key\"}");
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, resolver.resolve(invalidKey));
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, AiErrorResolver.resolveMessage(invalidKey));

        // 包装多层也要能识别到根因
        Throwable wrapped = new RuntimeException("调用失败", unwired);
        assertTrue(AiErrorResolver.isMissingModelKey(wrapped));
        assertEquals(AiErrorResolver.MISSING_API_KEY_HINT, AiErrorResolver.describeStreamFailure(wrapped));
    }

    @Test
    @DisplayName("Qdrant 未连接 -> 统一中文提示")
    void qdrantUnavailableHint() {
        Throwable e = io.grpc.Status.UNAVAILABLE.withDescription("io exception").asRuntimeException();
        assertTrue(AiErrorResolver.isQdrantUnavailable(e));
        assertFalse(AiErrorResolver.isMissingModelKey(e));
        assertEquals(AiErrorResolver.QDRANT_UNAVAILABLE_HINT, AiErrorResolver.resolveMessage(e));
        assertEquals(AiErrorResolver.QDRANT_UNAVAILABLE_HINT, AiErrorResolver.describeStreamFailure(e));
    }

    @Test
    @DisplayName("普通业务异常不被误判为缺 Key")
    void normalErrorNotMissingKey() {
        assertFalse(AiErrorResolver.isMissingModelKey(new IllegalArgumentException("文档解析失败")));
        assertFalse(AiErrorResolver.isMissingModelKey(new RuntimeException("HTTP 403 Forbidden")));
    }

    @Test
    @DisplayName("流式异常：连接重置/Stream processing failed -> 友好中文提示")
    void describeStreamFailure() {
        String a = AiErrorResolver.describeStreamFailure(new IllegalStateException(
                "Stream processing failed", new java.net.SocketException("Connection reset")));
        assertEquals("模型连接中断，请稍后重试", a);
        String b = AiErrorResolver.describeStreamFailure(new RuntimeException("Read timed out"));
        assertEquals("模型连接中断，请稍后重试", b);
        String c = AiErrorResolver.describeStreamFailure(new RuntimeException("业务错误提示"));
        assertEquals("业务错误提示", c);
    }

    @Test
    @DisplayName("HTTP 401 -> 人话提示指向 Key 检查")
    void resolve_401() {
        Throwable e = new RuntimeException("HTTP 401 Unauthorized");
        String msg = resolver.resolve(e);
        assertTrue(msg.contains("API Key"), msg);
        assertEquals(401, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("HTTP 403 -> 提示开通模型权限")
    void resolve_403() {
        Throwable e = new RuntimeException("HTTP 403 Forbidden");
        String msg = resolver.resolve(e);
        assertTrue(msg.contains("开通") || msg.contains("权限"), msg);
        assertEquals(403, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("HTTP 404 -> 提示模型不存在")
    void resolve_404() {
        Throwable e = new RuntimeException("HTTP 404 Not Found");
        assertTrue(resolver.resolve(e).contains("模型不存在"));
        assertEquals(404, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("HTTP 429 -> 提示频率/额度")
    void resolve_429() {
        Throwable e = new RuntimeException("HTTP 429 Too Many Requests");
        assertTrue(resolver.resolve(e).contains("频繁") || resolver.resolve(e).contains("额度"));
        assertEquals(429, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("百炼业务码 InvalidApiKey -> 401")
    void resolve_aliInvalidApiKey() {
        Throwable e = new RuntimeException("{\"code\":\"InvalidApiKey\",\"message\":\"bad key\"}");
        assertTrue(resolver.resolve(e).contains("API Key"));
        assertEquals(401, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("百炼业务码 AccessDenied -> 403")
    void resolve_aliAccessDenied() {
        Throwable e = new RuntimeException("{\"code\":\"AccessDenied\",\"message\":\"no permission\"}");
        assertTrue(resolver.resolve(e).contains("权限") || resolver.resolve(e).contains("开通"));
        assertEquals(403, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("百炼业务码 Throttling -> 429")
    void resolve_aliThrottling() {
        Throwable e = new RuntimeException("{\"code\":\"Throttling\",\"message\":\"slow down\"}");
        assertEquals(429, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("服务端 5xx -> 502")
    void resolve_5xx() {
        Throwable e = new RuntimeException("HTTP 500 Internal Server Error");
        assertEquals(502, resolver.resolveCode(e));
    }

    @Test
    @DisplayName("超时关键字 -> 超时人话")
    void resolve_timeout() {
        assertTrue(resolver.resolve(new RuntimeException("Read timed out")).contains("超时"));
        assertTrue(resolver.resolve(new RuntimeException("Connection timeout")).contains("超时"));
    }

    @Test
    @DisplayName("连接拒绝 -> 网络人话")
    void resolve_connectionRefused() {
        assertTrue(resolver.resolve(new RuntimeException("Connection refused")).contains("网络")
                || resolver.resolve(new RuntimeException("Connection refused")).contains("连接"));
    }

    @Test
    @DisplayName("根因提取：包装多层的异常取最底层信息")
    void resolve_rootCause() {
        Throwable root = new RuntimeException("HTTP 401 from dashscope sdk");
        Throwable wrapper = new IllegalStateException("wrap1", root);
        Throwable outer = new RuntimeException("wrap2", wrapper);
        String msg = resolver.resolve(outer);
        assertTrue(msg.contains("API Key"), msg);
        assertEquals(401, resolver.resolveCode(outer));
    }

    @Test
    @DisplayName("Null message 不抛异常，走兜底人话")
    void resolve_nullMessage() {
        String msg = resolver.resolve(new RuntimeException());
        assertNotNull(msg);
        assertFalse(msg.isBlank());
    }

    @Test
    @DisplayName("isPermanent：4xx 为永久性错误")
    void isPermanent_4xx() {
        assertTrue(resolver.isPermanent(new RuntimeException("HTTP 401 x")));
        assertTrue(resolver.isPermanent(new RuntimeException("HTTP 403 x")));
        assertTrue(resolver.isPermanent(new RuntimeException("HTTP 404 x")));
    }

    @Test
    @DisplayName("isPermanent：NonTransientAiException 为永久性错误")
    void isPermanent_nonTransient() {
        assertTrue(resolver.isPermanent(new NonTransientAiException("no retry")));
    }

    @Test
    @DisplayName("isPermanent：5xx / 超时为可重试")
    void isPermanent_transient() {
        assertFalse(resolver.isPermanent(new RuntimeException("HTTP 500 x")));
        assertFalse(resolver.isPermanent(new RuntimeException("Read timed out")));
    }

    @Test
    @DisplayName("真实 HttpClientErrorException 也能识别 401")
    void resolve_springClientException() {
        Throwable e = HttpClientErrorException.create(
                HttpStatus.UNAUTHORIZED, "Unauthorized", org.springframework.http.HttpHeaders.EMPTY, new byte[0], null);
        assertEquals(401, resolver.resolveCode(e));
    }
}
