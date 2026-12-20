package com.jrl.controller;

import com.jrl.common.FlowerRagResponse;
import com.jrl.common.MultimodalResponse;
import com.jrl.common.Result;
import com.jrl.service.MultimodalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 多模态 Controller 纯 mock 测试：入参校验与成功路径。 */
class MultimodalControllerTest {

    @Mock private MultimodalService multimodalService;
    private MultimodalController controller;

    private static MultipartFile img() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1, 2});
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new MultimodalController(multimodalService);
    }

    @Test
    @DisplayName("flower-rag 成功返回 code=200")
    void flowerRagOk() throws Exception {
        FlowerRagResponse r = new FlowerRagResponse();
        r.setFlowerName("玫瑰");
        when(multimodalService.flowerRag(any(), any(), any())).thenReturn(r);
        Result<FlowerRagResponse> out = controller.flowerRag(img(), "org1", null);
        assertEquals(200, out.getCode());
        assertEquals("玫瑰", out.getData().getFlowerName());
    }

    @Test
    @DisplayName("flower-rag 空文件返回 400")
    void flowerRagEmpty() {
        MultipartFile empty = new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[0]);
        Result<FlowerRagResponse> out = controller.flowerRag(empty, null, null);
        assertEquals(400, out.getCode());
        verifyNoInteractions(multimodalService);
    }

    @Test
    @DisplayName("image-chat 参数错误返回 400")
    void imageChatBad() throws Exception {
        when(multimodalService.imageChat(any(), any(), any()))
                .thenThrow(new IllegalArgumentException("只支持图片格式"));
        Result<MultimodalResponse> out = controller.imageChat(img(), "general", "x");
        assertEquals(400, out.getCode());
    }

    @Test
    @DisplayName("diagnose 成功返回多图结果")
    void diagnoseOk() throws Exception {
        MultimodalResponse r = new MultimodalResponse();
        r.setImageCount(2);
        when(multimodalService.diagnose(anyList(), any(), any())).thenReturn(r);
        Result<MultimodalResponse> out = controller.diagnose(List.of(img(), img()), "disease", "x");
        assertEquals(200, out.getCode());
        assertEquals(2, out.getData().getImageCount());
    }

    @Test
    @DisplayName("scenes 返回场景清单")
    void scenes() {
        when(multimodalService.scenes()).thenReturn(List.of(Map.of("key", "FLOWER")));
        Result<List<Map<String, String>>> out = controller.scenes();
        assertEquals(200, out.getCode());
        assertEquals(1, out.getData().size());
    }
}
