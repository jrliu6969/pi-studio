package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jrl.common.VisionScene;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.util.AiErrorResolver;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 通用视觉服务纯 mock 测试：图片压缩链路、错误归一化、场景解析。
 */
class VisionServiceImplTest {

    @Mock
    private ChatClient.Builder builder;

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callSpec;

    private VisionServiceImpl service;

    private static byte[] tinyJpeg() {
        try {
            BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 4, 4);
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "jpg", bos);
            return bos.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt(any(Prompt.class))).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn("识别内容");

        ModelRouterProperties props = new ModelRouterProperties();
        props.setAiProvider("dashscope");
        service = new VisionServiceImpl(builder, new ModelOptionsFactory(props), new AiErrorResolver());
        ReflectionTestUtils.setField(service, "modelName", "qwen3-vl-plus");
        ReflectionTestUtils.setField(service, "temperature", 0.1);
        ReflectionTestUtils.setField(service, "maxOutputTokens", 800);
        ReflectionTestUtils.setField(service, "timeoutSeconds", 15L);
        ReflectionTestUtils.setField(service, "maxWidth", 512);
        ReflectionTestUtils.setField(service, "maxHeight", 512);
        ReflectionTestUtils.setField(service, "jpegQuality", 0.7f);
        ReflectionTestUtils.setField(service, "ocrPrompt", "OCR提示");
        ReflectionTestUtils.setField(service, "ocrQuestion", "OCR问题");
        ReflectionTestUtils.setField(service, "pdfRenderDpi", 130f);
    }

    @Test
    @DisplayName("单图问答返回模型内容")
    void describe() {
        String out = service.describe(tinyJpeg(), "你是专家", "这是什么");
        assertEquals("识别内容", out);
        verify(chatClient).prompt(any(Prompt.class));
    }

    @Test
    @DisplayName("多图问答可处理两张图片")
    void describeMultiple() {
        String out = service.describeMultiple(List.of(tinyJpeg(), tinyJpeg()), "比较", "区别");
        assertEquals("识别内容", out);
    }

    @Test
    @DisplayName("空图片列表被拒绝")
    void emptyImages() {
        assertThrows(Exception.class, () -> service.describeMultiple(List.of(), "x", "y"));
    }

    @Test
    @DisplayName("场景解析：大小写、中文、非法回退")
    void sceneParse() {
        assertEquals(VisionScene.FLOWER, VisionScene.parse("flower"));
        assertEquals(VisionScene.DISEASE, VisionScene.parse("叶片病害"));
        assertEquals(VisionScene.GENERAL, VisionScene.parse("garbage"));
        assertEquals(VisionScene.GENERAL, VisionScene.parse(null));
    }
}
