package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.jrl.cache.ImageCache;
import com.jrl.common.AiCallException;
import com.jrl.common.AiLastError;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.util.AiErrorResolver;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * FlowerServiceImpl 纯 mock 单元测试：不启动 Spring 容器、不连真实模型、不需要网络。
 *
 * <p>用 Mockito mock 掉整条 AI 调用链（ChatClient.prompt().system().call().content()），
 * 聚焦验证业务规则：图片参数校验、缓存命中、失败不入缓存、连续失败熔断、超时与真实错误透传。</p>
 */
class FlowerServiceImplTest {

    @Mock
    private ChatClient.Builder builder;

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callSpec;

    private ImageCache cache;
    private FlowerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        AiLastError.clear();
        cache = new ImageCache();
        cache.clear();

        // 默认链路：prompt -> spec -> system -> spec -> call -> content
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt(any(Prompt.class))).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn("玫瑰花");

        ModelRouterProperties props = new ModelRouterProperties();
        props.setAiProvider("dashscope");
        service = new FlowerServiceImpl(builder, cache, new AiErrorResolver(), new ModelOptionsFactory(props));

        // 注入 @Value 字段（无 Spring 容器）
        ReflectionTestUtils.setField(service, "modelName", "qwen3-vl-plus");
        ReflectionTestUtils.setField(service, "temperature", 0.1);
        ReflectionTestUtils.setField(service, "maxOutputTokens", 200);
        ReflectionTestUtils.setField(service, "systemPrompt", "你是花卉识别专家");
        ReflectionTestUtils.setField(service, "defaultQuestion", "这是什么花？");
        ReflectionTestUtils.setField(service, "maxWidth", 512);
        ReflectionTestUtils.setField(service, "maxHeight", 512);
        ReflectionTestUtils.setField(service, "jpegQuality", 0.7f);
        ReflectionTestUtils.setField(service, "enhanceContrast", false);
        ReflectionTestUtils.setField(service, "cacheTtlMinutes", 10L);
        ReflectionTestUtils.setField(service, "aiTimeoutSeconds", 3L);
        ReflectionTestUtils.setField(service, "allowLocalPath", true);
    }

    // ---------- 图片参数校验（不触发 AI） ----------

    @Test
    @DisplayName("空文件 -> 返回提示且不调用模型")
    void emptyFile() throws IOException {
        MultipartFile file = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);
        String r = service.recognizeFlowerByMultipartFile(file, null);
        assertTrue(r.contains("请选择"));
        verify(chatClient, never()).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("非图片 MIME -> 返回提示且不调用模型")
    void nonImageType() throws IOException {
        MultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes());
        String r = service.recognizeFlowerByMultipartFile(file, null);
        assertTrue(r.contains("只支持图片"));
        verify(chatClient, never()).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("路径不存在 -> 返回提示且不调用模型")
    void pathNotFound() {
        String r = service.recognizeFlowerByPath("D:/definitely/not/exist.jpg", null);
        assertTrue(r.contains("不存在"));
        verify(chatClient, never()).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("本地路径识花默认关闭")
    void pathDisabledByDefault() {
        ReflectionTestUtils.setField(service, "allowLocalPath", false);
        String r = service.recognizeFlowerByPath("D:/x.jpg", null);
        assertTrue(r.contains("已禁用"));
        verify(chatClient, never()).prompt(any(Prompt.class));
    }

    // ---------- 缓存 ----------

    @Test
    @DisplayName("首次调用成功入缓存，第二次相同图片命中缓存不重复调模型")
    void cacheHit() throws IOException {
        MultipartFile file = flowerImage();
        String r1 = service.recognizeFlowerByMultipartFile(file, "这是什么花？");
        assertEquals("玫瑰花", r1);
        assertEquals(1, cache.size());
        verify(chatClient, times(1)).prompt(any(Prompt.class));

        String r2 = service.recognizeFlowerByMultipartFile(file, "这是什么花？");
        assertEquals("玫瑰花", r2);
        // 缓存命中不应再次调用模型，总调用次数仍为 1
        verify(chatClient, times(1)).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("失败结果不入缓存")
    void failedResultNotCached() throws IOException {
        when(callSpec.content()).thenThrow(new RuntimeException("HTTP 401 Unauthorized"));
        MultipartFile file = flowerImage();

        AiCallException ex =
                assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(401, ex.getCode());
        assertEquals(0, cache.size(), "失败结果绝不能固化进缓存");
    }

    // ---------- 熔断 ----------

    @Test
    @DisplayName("连续失败达到阈值后触发熔断，第三次秒级返回且不再调用模型")
    void circuitBreaker() throws IOException {
        when(callSpec.content()).thenThrow(new RuntimeException("HTTP 403 Forbidden"));
        MultipartFile file = flowerImage();

        assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(2, service.getConsecutiveFailures());
        assertTrue(service.isCircuitOpen());

        AiCallException third =
                assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(503, third.getCode());
        assertTrue(third.getMessage().contains("熔断"));
        // 熔断后第三次调用不应再打模型，总调用次数仍为 2
        verify(chatClient, times(2)).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("成功后重置连续失败计数")
    void successResetsFailures() throws IOException {
        MultipartFile file = flowerImage();
        when(callSpec.content()).thenThrow(new RuntimeException("HTTP 500 Error"));
        assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(1, service.getConsecutiveFailures());

        reset(callSpec);
        when(callSpec.content()).thenReturn("向日葵");
        String r = service.recognizeFlowerByMultipartFile(file, "q");
        assertEquals("向日葵", r);
        assertEquals(0, service.getConsecutiveFailures(), "成功应清零失败计数");
        assertFalse(service.isCircuitOpen());
    }

    // ---------- 超时与真实错误透传 ----------

    @Test
    @DisplayName("AI 调用超时 -> 504 人话提示")
    void timeout() throws IOException {
        ReflectionTestUtils.setField(service, "aiTimeoutSeconds", 1L);
        when(callSpec.content()).thenAnswer(inv -> {
            Thread.sleep(4000);
            return "too late";
        });
        MultipartFile file = flowerImage();

        AiCallException ex =
                assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(504, ex.getCode());
        assertTrue(ex.getMessage().contains("超时"));
    }

    @Test
    @DisplayName("超时但底层已有永久性错误 -> 返回真实原因而非误导为超时")
    void timeoutRevealsPermanentError() throws IOException {
        ReflectionTestUtils.setField(service, "aiTimeoutSeconds", 1L);
        AiLastError.recordPermanent("{\"code\":\"InvalidApiKey\"}", System.currentTimeMillis());
        when(callSpec.content()).thenAnswer(inv -> {
            Thread.sleep(4000);
            return "too late";
        });
        MultipartFile file = flowerImage();

        AiCallException ex =
                assertThrows(AiCallException.class, () -> service.recognizeFlowerByMultipartFile(file, "q"));
        assertEquals(401, ex.getCode(), "应透传 401 而非 504");
        assertTrue(ex.getMessage().contains("API Key"), ex.getMessage());
    }

    // ---------- 辅助 ----------

    /** 生成一张有效 PNG 图片作为上传文件。 */
    private MultipartFile flowerImage() throws IOException {
        BufferedImage img = new BufferedImage(120, 90, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(60, 160, 80));
        g.fillRect(0, 0, 120, 90);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return new MockMultipartFile("file", "flower.png", "image/png", baos.toByteArray());
    }
}
