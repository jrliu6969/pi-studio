package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jrl.common.AnswerResponse;
import com.jrl.common.FlowerRagResponse;
import com.jrl.common.MultimodalResponse;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.FlowerService;
import com.jrl.service.VisionService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 多模态编排层纯 mock 测试：识花联动、图片问答、多图诊断、场景清单。
 * 不启动容器、不连真实模型。
 */
class MultimodalServiceImplTest {

    @Mock
    private FlowerService flowerService;

    @Mock
    private AdvancedRagService advancedRagService;

    @Mock
    private VisionService visionService;

    private MultimodalServiceImpl service;

    private static MultipartFile img(String name) {
        return new MockMultipartFile("file", name, "image/jpeg", new byte[] {1, 2, 3});
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new MultimodalServiceImpl(flowerService, advancedRagService, visionService);
        ReflectionTestUtils.setField(service, "knowMoreTemplate", "%s这种植物如何养护？是否有毒？请结合知识库回答。");
        ReflectionTestUtils.setField(service, "visionModel", "qwen3-vl-plus");
    }

    @Test
    @DisplayName("M1 识花联动：花名注入 RAG 问题并组合答案")
    void flowerRagHit() throws IOException {
        when(flowerService.recognizeFlowerByMultipartFile(any(), anyString())).thenReturn("月季");
        when(advancedRagService.askWithOrgan(anyString(), any(), anyList()))
                .thenReturn(new AnswerResponse("月季喜阳，需勤修剪；无毒。", List.of(Map.of("filename", "花卉手册.pdf"))));

        FlowerRagResponse out = service.flowerRag(img("r.jpg"), "org1", null);

        assertEquals("月季", out.getFlowerName());
        assertTrue(out.isKnowledgeHit());
        assertTrue(out.getCombinedAnswer().contains("识别结果：月季"));
        assertTrue(out.getCombinedAnswer().contains("知识库补充"));
        assertEquals(1, out.getReferences().size());
        verify(advancedRagService).askWithOrgan(contains("月季"), eq("org1"), anyList());
        assertTrue(out.getTotalMs() >= 0);
    }

    @Test
    @DisplayName("M1 识花失败时不查知识库")
    void flowerRagRecognitionFail() throws IOException {
        when(flowerService.recognizeFlowerByMultipartFile(any(), anyString())).thenReturn("未知花卉");

        FlowerRagResponse out = service.flowerRag(img("x.jpg"), null, null);

        assertFalse(out.isKnowledgeHit());
        assertTrue(out.getCombinedAnswer().startsWith("识花未成功"));
        verifyNoInteractions(advancedRagService);
    }

    @Test
    @DisplayName("M1 知识库未命中：给出补充资料提示")
    void flowerRagMiss() throws IOException {
        when(flowerService.recognizeFlowerByMultipartFile(any(), anyString())).thenReturn("君子兰");
        when(advancedRagService.askWithOrgan(anyString(), any(), anyList()))
                .thenReturn(new AnswerResponse("根据已知信息无法回答", List.of()));

        FlowerRagResponse out = service.flowerRag(img("j.jpg"), null, null);

        assertFalse(out.isKnowledgeHit());
        assertTrue(out.getCombinedAnswer().contains("知识库暂无"));
    }

    @Test
    @DisplayName("M2 通用图片问答：场景模板与问题透传")
    void imageChat() throws IOException {
        when(visionService.describe(any(byte[].class), anyString(), anyString()))
                .thenReturn("这是一张产品图");

        MultimodalResponse out = service.imageChat(img("p.jpg"), "GENERAL", "这是什么？");

        assertEquals("GENERAL", out.getScene());
        assertEquals("通用图片问答", out.getSceneLabel());
        assertEquals("这是一张产品图", out.getAnswer());
        assertEquals(1, out.getImageCount());
        verify(visionService).describe(any(byte[].class), contains("图像理解"), eq("这是什么？"));
    }

    @Test
    @DisplayName("M2 非法文件类型被拒绝")
    void imageChatBadType() {
        MultipartFile text = new MockMultipartFile("file", "a.txt", "text/plain", new byte[] {1});
        assertThrows(IllegalArgumentException.class, () -> service.imageChat(text, "general", "x"));
    }

    @Test
    @DisplayName("M3 多图诊断：多张图走 describeMultiple 并附成本提示")
    void diagnoseMultiple() throws IOException {
        when(visionService.describeMultiple(anyList(), anyString(), anyString()))
                .thenReturn("疑似叶斑病");

        MultimodalResponse out = service.diagnose(List.of(img("a.jpg"), img("b.jpg")), "DISEASE", "叶子怎么了？");

        assertEquals("DISEASE", out.getScene());
        assertEquals(2, out.getImageCount());
        assertTrue(out.getAnswer().contains("2 张图片"));
        assertTrue(out.getAnswer().contains("疑似叶斑病"));
        verify(visionService).describeMultiple(anyList(), contains("植物病理"), eq("叶子怎么了？"));
    }

    @Test
    @DisplayName("M3 超过 6 张图被拒绝")
    void diagnoseTooMany() {
        List<MultipartFile> many = List.of(img("1"), img("2"), img("3"), img("4"), img("5"), img("6"), img("7"));
        assertThrows(IllegalArgumentException.class, () -> service.diagnose(many, "general", null));
    }

    @Test
    @DisplayName("场景清单返回 3 个模板")
    void scenes() {
        List<Map<String, String>> scenes = service.scenes();
        assertEquals(3, scenes.size());
        assertTrue(scenes.stream().anyMatch(m -> "FLOWER".equals(m.get("key"))));
        assertTrue(scenes.stream().anyMatch(m -> "DISEASE".equals(m.get("key"))));
    }
}
