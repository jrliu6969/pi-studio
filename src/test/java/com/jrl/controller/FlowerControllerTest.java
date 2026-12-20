package com.jrl.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

import com.jrl.common.Result;
import com.jrl.service.FlowerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * FlowerController 纯 mock 单元测试：验证"失败文本必须以非 200 返回"的错误语义。
 *
 * <p>背景：前端 rawCall 以 json.code!==200 判错。若 service 返回失败字符串却包在
 * Result.success(200) 里，前端会误标为成功——本测试锁死这个契约，防止回归。</p>
 */
class FlowerControllerTest {

    @Mock
    private FlowerService flowerService;

    private FlowerController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new FlowerController();
        ReflectionTestUtils.setField(controller, "flowerService", flowerService);
    }

    @Test
    @DisplayName("路径识花：成功文本 -> code=200")
    void recognize_success() {
        when(flowerService.recognizeFlowerByPath(anyString(), nullable(String.class)))
                .thenReturn("玫瑰花");
        Result<String> r = controller.recognizeByPath("D:/x.jpg", null);
        assertEquals(200, r.getCode());
        assertEquals("玫瑰花", r.getData());
    }

    @Test
    @DisplayName("路径识花：失败文本（文件不存在）-> code=400，不再误标成功")
    void recognize_failureText() {
        when(flowerService.recognizeFlowerByPath(anyString(), nullable(String.class)))
                .thenReturn("图片文件不存在：D:/x.jpg");
        Result<String> r = controller.recognizeByPath("D:/x.jpg", null);
        assertEquals(400, r.getCode(), "失败文本必须以非 200 返回");
    }

    @Test
    @DisplayName("路径识花：本地路径功能禁用提示 -> code=400")
    void recognize_disabledByDefault() {
        when(flowerService.recognizeFlowerByPath(anyString(), nullable(String.class)))
                .thenReturn("本地路径识花已禁用（如确需使用请设置 FLOWER_ALLOW_LOCAL_PATH=true）");
        Result<String> r = controller.recognizeByPath("D:/x.jpg", null);
        assertEquals(400, r.getCode());
    }

    @Test
    @DisplayName("路径识花：service 返回 null -> 判为失败")
    void recognize_null() {
        when(flowerService.recognizeFlowerByPath(anyString(), nullable(String.class)))
                .thenReturn(null);
        Result<String> r = controller.recognizeByPath("D:/x.jpg", null);
        assertEquals(400, r.getCode());
    }

    @Test
    @DisplayName("上传识花：成功文本 -> code=200")
    void upload_success() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "f.png", "image/png", new byte[] {1, 2, 3});
        when(flowerService.recognizeFlowerByMultipartFile(any(), nullable(String.class)))
                .thenReturn("向日葵");
        Result<String> r = controller.recognizeByUpload(file, null);
        assertEquals(200, r.getCode());
    }

    @Test
    @DisplayName("上传识花：空文件 -> code=400 且不触碰 service")
    void upload_empty() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "f.png", "image/png", new byte[0]);
        Result<String> r = controller.recognizeByUpload(file, null);
        assertEquals(400, r.getCode());
        verifyNoInteractions(flowerService);
    }

    @Test
    @DisplayName("上传识花：非图片 MIME -> code=400 且不触碰 service")
    void upload_nonImage() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes());
        Result<String> r = controller.recognizeByUpload(file, null);
        assertEquals(400, r.getCode());
        verifyNoInteractions(flowerService);
    }

    @Test
    @DisplayName("上传识花：service 返回失败文本 -> code=500（走 error 分支）")
    void upload_failureText() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "f.png", "image/png", new byte[] {1, 2});
        when(flowerService.recognizeFlowerByMultipartFile(any(), nullable(String.class)))
                .thenReturn("无法解析图片");
        Result<String> r = controller.recognizeByUpload(file, null);
        assertEquals(500, r.getCode(), "上传失败文本走 Result.error（500）分支");
    }

    @Test
    @DisplayName("health / cache 接口契约")
    void healthAndCache() {
        when(flowerService.getCacheSize()).thenReturn(3);
        assertEquals("OK", controller.health().getData());
        assertEquals(200, controller.health().getCode());
        assertEquals(3, controller.cacheStats().getData());
        assertEquals(200, controller.clearCache().getCode());
        verify(flowerService).clearCache();
    }
}
