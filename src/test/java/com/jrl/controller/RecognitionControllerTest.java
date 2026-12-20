package com.jrl.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jrl.common.RecognitionResponse;
import com.jrl.common.Result;
import com.jrl.service.RecognitionService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

/** RecognitionController 单元测试：分支路径与查询参数透传、目录返回。 */
class RecognitionControllerTest {

    @Mock
    private RecognitionService recognitionService;

    private RecognitionController controller;

    private static MultipartFile img() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[] {1, 2});
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new RecognitionController(recognitionService);
    }

    @Test
    @DisplayName("路径分支识别：/recognition/{domain}/{branch}")
    void recognizeByBranch() throws Exception {
        RecognitionResponse r = new RecognitionResponse();
        r.setDomain("animal");
        r.setBranch("cat_breed");
        r.setData(Map.of("name", "英短"));
        MultipartFile f = img();
        when(recognitionService.recognize("animal", "cat_breed", f, "品种")).thenReturn(r);

        Result<RecognitionResponse> out = controller.recognizeByBranch("animal", "cat_breed", f, "品种");
        assertEquals(200, out.getCode());
        assertEquals("英短", out.getData().getData().get("name"));
    }

    @Test
    @DisplayName("查询参数分支识别：/recognition/{domain}?branch=")
    void recognizeByParam() throws Exception {
        RecognitionResponse r = new RecognitionResponse();
        MultipartFile f = img();
        when(recognitionService.recognize("object", "food", f, null)).thenReturn(r);

        Result<RecognitionResponse> out = controller.recognize("object", f, "food", null);
        assertEquals(200, out.getCode());
        verify(recognitionService).recognize(eq("object"), eq("food"), any(), isNull());
    }

    @Test
    @DisplayName("目录接口透传")
    void catalog() {
        when(recognitionService.catalog()).thenReturn(List.of(Map.of("key", "flower")));
        Result<List<Map<String, Object>>> out = controller.catalog();
        assertEquals(200, out.getCode());
        assertEquals(1, out.getData().size());
    }
}
