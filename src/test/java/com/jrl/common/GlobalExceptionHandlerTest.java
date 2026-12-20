package com.jrl.common;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.util.AiErrorResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/** GlobalExceptionHandler 纯单元测试：异常 -> Result 错误码映射契约。 */
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        ReflectionTestUtils.setField(handler, "errorResolver", new AiErrorResolver());
    }

    @Test
    @DisplayName("AiCallException 原样透传 code 与 message")
    void aiCallException() {
        Result<Void> r = handler.handleAiCall(new AiCallException(401, "API Key 无效"));
        assertEquals(401, r.getCode());
        assertEquals("API Key 无效", r.getMessage());
    }

    @Test
    @DisplayName("AiCallException 包裹模型未装配时转为统一的缺 Key 提示")
    void aiCallExceptionMissingModel() {
        Result<Void> r = handler.handleAiCall(
                new AiCallException(502, "当前供应商 dashscope 的聊天模型未装配（Bean: dashscopeChatModel），请检查对应配置"));
        assertEquals(502, r.getCode());
        assertEquals(com.jrl.util.AiErrorResolver.MISSING_API_KEY_HINT, r.getMessage());
    }

    @Test
    @DisplayName("非法参数 -> 400")
    void illegalArgument() {
        Result<Void> r = handler.handleIllegalArgument(new IllegalArgumentException("机构 ID 不合法"));
        assertEquals(400, r.getCode());
        assertTrue(r.getMessage().contains("不合法"));
    }

    @Test
    @DisplayName("上传过大 -> 413")
    void uploadTooLarge() {
        Result<Void> r = handler.handleUploadTooLarge(new MaxUploadSizeExceededException(10));
        assertEquals(413, r.getCode());
        assertTrue(r.getMessage().contains("10MB"));
    }

    @Test
    @DisplayName("MultipartException -> 400")
    void multipart() {
        Result<Void> r = handler.handleMultipart(new MultipartException("bad request"));
        assertEquals(400, r.getCode());
    }

    @Test
    @DisplayName("权限不足 -> 403")
    void accessDenied() {
        Result<Void> r = handler.handleAccessDenied(
                new org.springframework.security.access.AccessDeniedException("Access Denied"));
        assertEquals(403, r.getCode());
        assertTrue(r.getMessage().contains("权限"));
    }

    @Test
    @DisplayName("未捕获异常 -> 500 且不泄漏技术堆栈")
    void unexpected() {
        Result<Void> r = handler.handleUnexpected(new RuntimeException("HTTP 500 boom"));
        assertEquals(500, r.getCode());
        assertFalse(r.getMessage().contains("RuntimeException"), "不应暴露技术异常类名");
    }
}
