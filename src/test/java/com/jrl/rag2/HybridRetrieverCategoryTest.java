package com.jrl.rag2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

/** 混合检索按资料分类过滤测试。 */
class HybridRetrieverCategoryTest {

    @Mock
    private VectorStore vectorStore;

    private Bm25Index bm25Index;
    private HybridRetriever retriever;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        bm25Index = new Bm25Index();
        retriever = new HybridRetriever(vectorStore, bm25Index);
        ReflectionTestUtils.setField(retriever, "vectorTopK", 12);
        ReflectionTestUtils.setField(retriever, "bm25TopK", 12);
        ReflectionTestUtils.setField(retriever, "fuseTopK", 8);
        ReflectionTestUtils.setField(retriever, "similarityThreshold", 0.35);
    }

    @Test
    @DisplayName("向量检索请求携带租户与分类过滤表达式")
    void vectorFilterContainsTenantAndCategories() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        retriever.retrieve("月季怎么养", "o1", List.of("养护手册", "制度"));

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        assertNotNull(captor.getValue().getFilterExpression(), "应附加过滤表达式");
        String expr = captor.getValue().getFilterExpression().toString();
        assertTrue(expr.contains("organId") && expr.contains("o1"), expr);
        assertTrue(expr.contains("category") && expr.contains("养护手册"), expr);
        assertTrue(expr.contains("制度"), expr);
    }

    @Test
    @DisplayName("BM25 结果按文档分类过滤")
    void bm25ResultsFilteredByCategory() {
        Document care = Document.builder()
                .id("d1")
                .text("月季养护方法，喜阳光勤浇水")
                .metadata(Map.of("filename", "care.pdf", "category", "养护手册"))
                .build();
        Document policy = Document.builder()
                .id("d2")
                .text("月季采购报销流程")
                .metadata(Map.of("filename", "policy.pdf", "category", "制度"))
                .build();
        bm25Index.add("o1", "d1", care.getText(), care);
        bm25Index.add("o1", "d2", policy.getText(), policy);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        List<HybridRetriever.Hit> hits = retriever.retrieve("月季", "o1", List.of("养护手册"));

        assertEquals(1, hits.size());
        assertEquals("care.pdf", hits.get(0).document().getMetadata().get("filename"));
    }

    @Test
    @DisplayName("空文本切片不会进入融合结果（避免 Rerank 空文档报错）")
    void blankDocsIgnored() {
        Document blank = new Document("   ", Map.of("filename", "empty.pdf", "category", "知识点总结"));
        Document valid = Document.builder()
                .id("d1")
                .text("PMP 知识点汇总")
                .metadata(Map.of("filename", "a.pdf", "category", "知识点总结"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(blank, valid));

        List<HybridRetriever.Hit> hits = retriever.retrieve("PMP", "o1", List.of("知识点总结"));

        assertEquals(1, hits.size());
        assertEquals("a.pdf", hits.get(0).document().getMetadata().get("filename"));
    }

    @Test
    @DisplayName("不传分类时保持原有行为不过滤")
    void noCategoryNoFilter() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        Document d = Document.builder()
                .id("d1")
                .text("月季养护")
                .metadata(Map.of("filename", "a.txt"))
                .build();
        bm25Index.add("o1", "d1", "月季养护", d);

        List<HybridRetriever.Hit> hits = retriever.retrieve("月季", "o1");
        assertEquals(1, hits.size());
    }
}
