package com.jrl.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.cache.ImageCache;
import com.jrl.common.RecognitionResponse;
import com.jrl.service.VisionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 通用拍照识别服务测试：分支解析、JSON 解析、缓存与错误校验。 */
class RecognitionServiceImplTest {

    @Mock private VisionService visionService;
    private ImageCache imageCache;
    private RecognitionServiceImpl service;

    private static final String JSON_ANSWER =
            "```json\n{\"name\":\"英国短毛猫\",\"confidence\":0.92,\"summary\":\"蓝猫\",\"breed\":\"英短\"}\n```";

    private static MultipartFile image(String name) {
        return new MockMultipartFile("file", name, "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2});
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        imageCache = new ImageCache();
        imageCache.clear();
        service = new RecognitionServiceImpl(visionService, imageCache, new ObjectMapper());
        ReflectionTestUtils.setField(service, "modelName", "qwen3-vl-plus");
        ReflectionTestUtils.setField(service, "cacheTtlMinutes", 5L);
        when(visionService.describe(any(), anyString(), anyString())).thenReturn(JSON_ANSWER);
    }

    @Test
    @DisplayName("按领域+分支识别：解析 JSON、回填元信息与默认问题")
    void recognizeParsesJson() throws Exception {
        RecognitionResponse out = service.recognize("animal", "cat_breed", image("cat.jpg"), null);

        assertEquals("animal", out.getDomain());
        assertEquals("动物", out.getDomainLabel());
        assertEquals("cat_breed", out.getBranch());
        assertEquals("猫咪品种识别", out.getBranchLabel());
        assertEquals("qwen3-vl-plus", out.getModel());
        assertFalse(out.isCached());
        assertNotNull(out.getData());
        assertEquals("英国短毛猫", out.getData().get("name"));
        assertEquals("英短", out.getData().get("breed"));
        verify(visionService).describe(any(), contains("猫咪品种"), eq("这是什么品种的猫？性格和饲养要注意什么？"));
    }

    @Test
    @DisplayName("相同图片+领域+分支+问题命中缓存，不重复调用模型")
    void cacheHit() throws Exception {
        service.recognize("object", "food", image("dish.jpg"), "热量高吗");
        RecognitionResponse second = service.recognize("object", "food", image("dish.jpg"), "热量高吗");

        assertTrue(second.isCached());
        verify(visionService, times(1)).describe(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("不同分支使用不同缓存键，不串结果")
    void cacheKeyIncludesBranch() throws Exception {
        service.recognize("flower", "species", image("same.jpg"), null);
        service.recognize("flower", "plant_care", image("same.jpg"), null);

        verify(visionService, times(2)).describe(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("模型输出非 JSON 时回退保留原文，data 为空")
    void nonJsonFallback() throws Exception {
        when(visionService.describe(any(), anyString(), anyString())).thenReturn("这是一只很可爱的猫");
        RecognitionResponse out = service.recognize("animal", "species", image("cat2.jpg"), null);

        assertNull(out.getData());
        assertEquals("这是一只很可爱的猫", out.getAnswer());
    }

    @Test
    @DisplayName("非法领域/分支/文件类型返回参数错误")
    void validation() {
        assertThrows(IllegalArgumentException.class,
                () -> service.recognize("unknown", "x", image("a.jpg"), null));
        assertThrows(IllegalArgumentException.class,
                () -> service.recognize("animal", "no_such_branch", image("a.jpg"), null));

        MultipartFile text = new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes());
        assertThrows(IllegalArgumentException.class,
                () -> service.recognize("object", "daily", text, null));

        MultipartFile empty = new MockMultipartFile("file", "e.jpg", "image/jpeg", new byte[0]);
        assertThrows(IllegalArgumentException.class,
                () -> service.recognize("object", "daily", empty, null));
    }

    @Test
    @DisplayName("目录接口返回三大领域及分支")
    void catalog() {
        assertEquals(3, service.catalog().size());
        assertTrue(service.catalog().stream().anyMatch(d -> "animal".equals(d.get("key"))));
        @SuppressWarnings("unchecked")
        var branches = (java.util.List<Map<String, Object>>) service.catalog().get(0).get("branches");
        assertTrue(branches.size() >= 5);
    }
}