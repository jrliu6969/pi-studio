package com.jrl.agent;

import com.jrl.config.model.ModelRouterProperties;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.FlowerService;
import com.jrl.service.RagQaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** AgentTools 单元测试：工具正确委派业务能力，并记录轨迹，异常转友好文本。 */
class AgentToolsTest {

    @Mock private FlowerService flowerService;
    @Mock private RagQaService ragQaService;
    @Mock private AdvancedRagService advancedRagService;
    @Mock private VectorStore vectorStore;

    private ModelRouterProperties props;
    private ToolTraceContext traceContext;
    private AgentTools tools;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        props = new ModelRouterProperties();
        props.setAiProvider("dashscope");
        traceContext = new ToolTraceContext();
        tools = new AgentTools(flowerService, ragQaService, advancedRagService,
                vectorStore, props, traceContext);
        traceContext.begin();
    }

    @Test
    @DisplayName("recognizeFlower 委派识花服务并记录轨迹")
    void recognizeFlower() {
        when(flowerService.recognizeFlowerByPath("D:/a.jpg", "什么花"))
                .thenReturn("这是玫瑰");
        String r = tools.recognizeFlower("D:/a.jpg", "什么花");
        assertEquals("这是玫瑰", r);
        List<ToolTrace> traces = traceContext.end();
        assertEquals(1, traces.size());
        assertEquals("recognizeFlower", traces.get(0).tool());
        assertTrue(traces.get(0).arguments().contains("D:/a.jpg"));
    }

    @Test
    @DisplayName("recognizeFlower 异常转友好文本，不抛出")
    void recognizeFlowerError() {
        when(flowerService.recognizeFlowerByPath(any(), any()))
                .thenThrow(new RuntimeException("boom"));
        String r = tools.recognizeFlower("D:/a.jpg", null);
        assertTrue(r.contains("识花失败"));
        assertFalse(r.contains("RuntimeException"));
        assertEquals("recognizeFlower", traceContext.end().get(0).tool());
    }

    @Test
    @DisplayName("searchKnowledgeBase：无 organId 走 ask")
    void searchNoTenant() {
        when(ragQaService.ask("报销政策")).thenReturn("报销标准如下");
        String r = tools.searchKnowledgeBase("报销政策", null);
        assertEquals("报销标准如下", r);
        verify(ragQaService).ask("报销政策");
        verify(ragQaService, never()).askWithTenant(any(), any());
    }

    @Test
    @DisplayName("searchKnowledgeBase：有 organId 走 askWithTenant")
    void searchWithTenant() {
        when(ragQaService.askWithTenant("报销政策", "org1")).thenReturn("机构报销标准");
        String r = tools.searchKnowledgeBase("报销政策", "org1");
        assertEquals("机构报销标准", r);
        verify(ragQaService).askWithTenant("报销政策", "org1");
    }

    @Test
    @DisplayName("searchKnowledgeBase 空结果 -> 提示语")
    void searchEmpty() {
        when(ragQaService.ask(any())).thenReturn("");
        assertEquals("知识库中没有相关信息", tools.searchKnowledgeBase("x", null));
    }

    @Test
    @DisplayName("retrieveDocuments：检索并返回文档片段")
    void retrieveDocuments() {
        Document doc = new Document("文档正文内容", Map.of("filename", "手册.pdf"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));
        String r = tools.retrieveDocuments("报销", null, null);
        assertTrue(r.contains("手册.pdf"));
        assertTrue(r.contains("文档正文内容"));
        assertEquals("retrieveDocuments", traceContext.end().get(0).tool());
    }

    @Test
    @DisplayName("retrieveDocuments：非法 organId 被拦截，转为友好文本")
    void retrieveDocumentsBadTenant() {
        String r = tools.retrieveDocuments("报销", "bad id!", null);
        assertTrue(r.contains("失败"));
        verifyNoInteractions(vectorStore);
    }

    @Test
    @DisplayName("retrieveDocuments：无结果提示")
    void retrieveDocumentsEmpty() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        assertEquals("未检索到相关文档", tools.retrieveDocuments("x", null, 5));
    }

    @Test
    @DisplayName("getSystemStatus：返回供应商/模型/熔断等状态")
    void systemStatus() {
        when(flowerService.getCacheSize()).thenReturn(3);
        when(flowerService.isCircuitOpen()).thenReturn(false);
        when(flowerService.getConsecutiveFailures()).thenReturn(0);
        String r = tools.getSystemStatus();
        assertTrue(r.contains("dashscope"));
        assertTrue(r.contains("缓存条目：3"));
        assertTrue(r.contains("熔断中：否"));
        assertEquals("getSystemStatus", traceContext.end().get(0).tool());
    }
}
