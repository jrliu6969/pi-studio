package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.rag2.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

/** RAG 2.0 编排层纯 mock 测试：不连模型、不连向量库。 */
class Rag2ServiceImplTest {

    @Mock
    private ChatClient.Builder builder;

    @Mock
    private ChatClient answerClient;

    @Mock
    private ChatClient rewriterClient;

    @Mock
    private ChatClient.ChatClientRequestSpec reqSpec;

    @Mock
    private ChatClient.CallResponseSpec callSpec;

    @Mock
    private VectorStore vectorStore;

    @Mock
    private org.springframework.beans.factory.ObjectProvider<com.alibaba.cloud.ai.model.RerankModel> rerankProvider;

    private Rag2ServiceImpl service;
    private Bm25Index bm25;
    private ModelOptionsFactory optionsFactory;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ModelRouterProperties props = new ModelRouterProperties();
        props.setAiProvider("dashscope");
        optionsFactory = new ModelOptionsFactory(props);

        // answerClient: builder.build() 返回 answerClient；prompt().system().user().options().call().content()
        when(builder.build()).thenReturn(answerClient);
        when(answerClient.prompt()).thenReturn(reqSpec);
        when(reqSpec.system(anyString())).thenReturn(reqSpec);
        when(reqSpec.user(anyString())).thenReturn(reqSpec);
        when(reqSpec.options(any())).thenReturn(reqSpec);
        when(reqSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn("月季喜阳，勤浇水。");
        when(rerankProvider.getIfAvailable()).thenReturn(null);

        bm25 = new Bm25Index();
        HybridRetriever retriever = new HybridRetriever(vectorStore, bm25);
        ReflectionTestUtils.setField(retriever, "vectorTopK", 12);
        ReflectionTestUtils.setField(retriever, "bm25TopK", 12);
        ReflectionTestUtils.setField(retriever, "fuseTopK", 8);
        ReflectionTestUtils.setField(retriever, "similarityThreshold", 0.35);

        ParentChildSplitter splitter = new ParentChildSplitter();
        // QueryRewriter 用同一个 builder（rewrite 关闭时不会调用，安全）
        QueryRewriter rewriter = new QueryRewriter(builder, optionsFactory);

        service = new Rag2ServiceImpl(
                builder, retriever, bm25, splitter, rewriter, optionsFactory, props, vectorStore, rerankProvider);
        ReflectionTestUtils.setField(service, "queryRewriteEnabled", false);
        ReflectionTestUtils.setField(service, "parentChildEnabled", true);
        ReflectionTestUtils.setField(service, "rerankEnabled", true);
        ReflectionTestUtils.setField(service, "childSize", 300);
        ReflectionTestUtils.setField(service, "parentSize", 1200);
        ReflectionTestUtils.setField(service, "overlap", 60);
    }

    @Test
    @DisplayName("纯向量问答：返回答案、引用、阶段轨迹")
    void askVectorOnly() {
        Document d = Document.builder()
                .id("d1")
                .text("月季喜阳勤浇水")
                .metadata(Map.of("filename", "花卉.pdf", "page", 3))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(d));

        var out = service.ask("月季怎么养？", "o1", List.of());

        assertEquals("月季喜阳，勤浇水。", out.getAnswer());
        assertFalse(out.getReferences().isEmpty());
        assertEquals("花卉.pdf", out.getReferences().get(0).get("filename"));
        assertEquals(3, out.getReferences().get(0).get("page"));
        assertEquals(1, out.getQueries().size());
        assertFalse(out.isQueryRewriteEnabled());
        assertTrue(out.isParentChildEnabled());
        assertFalse(out.getStages().isEmpty());
        assertFalse(out.getRetrievalTraces().isEmpty());
    }

    @Test
    @DisplayName("BM25 命中回填文档：无向量也能检索")
    void askBm25Only() {
        Document d = Document.builder()
                .id("b1")
                .text("君子兰养护要点")
                .metadata(Map.of("filename", "guide.txt"))
                .build();
        bm25.add("o1", "b1", "君子兰养护要点", d);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        var out = service.ask("君子兰", "o1", List.of());

        assertEquals("月季喜阳，勤浇水。", out.getAnswer());
        assertFalse(out.getReferences().isEmpty());
        assertEquals("guide.txt", out.getReferences().get(0).get("filename"));
        assertEquals("bm25", out.getReferences().get(0).get("source"));
    }

    @Test
    @DisplayName("父子切片：命中子切片后引用带 parentId")
    void askParentChildReference() {
        Document child = Document.builder()
                .id("p0-c0")
                .text("月季喜阳")
                .metadata(Map.of("filename", "book.txt", "level", "child", "parentId", "p0"))
                .build();
        Document parent = Document.builder()
                .id("p0")
                .text("月季喜阳，需要每天光照六小时以上并定期浇水")
                .metadata(Map.of("filename", "book.txt", "level", "parent"))
                .build();
        bm25.add("o1", "p0", "月季喜阳，需要每天光照六小时以上并定期浇水", parent);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(child));

        var out = service.ask("月季", "o1", List.of());

        assertTrue(out.getReferences().stream().anyMatch(r -> "p0".equals(r.get("parentId"))), "命中子切片时引用应带 parentId");
    }

    @Test
    @DisplayName("父子切片：命中子切片后上下文使用父切片全文")
    void askParentTextUsedInContext() {
        Document parent = Document.builder()
                .id("p1")
                .text("父切片全文：月季需要每天光照六小时")
                .metadata(Map.of("filename", "book.txt", "chunkLevel", "parent"))
                .build();
        Document child = Document.builder()
                .id("p1-c0")
                .text("月季喜阳")
                .metadata(Map.of("filename", "book.txt", "chunkLevel", "child", "parentId", "p1"))
                .build();
        bm25.addParent("o1", "p1", parent);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(child));

        service.ask("月季怎么养", "o1", List.of());

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(reqSpec).user(captor.capture());
        assertTrue(captor.getValue().contains("父切片全文"), "上下文应回填父切片，而不是只发子切片");
    }

    @Test
    @DisplayName("多轮历史：历史对话被拼进模型提示词")
    void askIncludesHistory() {
        Document d = Document.builder()
                .id("d1")
                .text("月季喜阳勤浇水")
                .metadata(Map.of("filename", "a.txt"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(d));

        service.ask(
                "那浇水频率呢",
                "o1",
                List.of(Map.of("role", "user", "content", "月季怎么养"), Map.of("role", "assistant", "content", "需要充足光照")));

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(reqSpec).user(captor.capture());
        String prompt = captor.getValue();
        assertTrue(prompt.contains("历史对话"));
        assertTrue(prompt.contains("月季怎么养"));
        assertTrue(prompt.contains("需要充足光照"));
        assertTrue(prompt.contains("那浇水频率呢"));
    }

    @Test
    @DisplayName("答案生成异常：降级为友好提示不抛异常")
    void answerFailureDegrades() {
        Document d = new Document("月季", Map.of("filename", "a.txt"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(d));
        when(callSpec.content()).thenThrow(new RuntimeException("boom"));

        var out = service.ask("月季", "o1", List.of());
        assertTrue(out.getAnswer().contains("生成回答时发生错误"));
    }

    @Test
    @DisplayName("Rerank：过滤空切片、截断超长文本，并映射回原始文档与来源")
    void rerankSanitizesDocsAndMapsBack() {
        com.alibaba.cloud.ai.model.RerankModel model = mock(com.alibaba.cloud.ai.model.RerankModel.class);
        when(rerankProvider.getIfAvailable()).thenReturn(model);
        Document blank = new Document("   ", Map.of("filename", "blank.pdf", "category", "备考资料"));
        Document longDoc = Document.builder()
                .id("long-1")
                .text("长".repeat(5000))
                .metadata(Map.of("filename", "long.pdf"))
                .build();
        Document shortDoc = Document.builder()
                .id("short-1")
                .text("短文档内容")
                .metadata(Map.of("filename", "short.pdf"))
                .build();
        when(model.call(any(com.alibaba.cloud.ai.model.RerankRequest.class))).thenAnswer(inv -> {
            com.alibaba.cloud.ai.model.RerankRequest req = inv.getArgument(0);
            List<Document> docs = req.getInstructions();
            assertEquals(2, docs.size(), "空切片不应发送给 Rerank");
            assertTrue(docs.stream()
                    .allMatch(d -> d.getText() != null && !d.getText().isBlank()));
            assertTrue(docs.stream().allMatch(d -> d.getText().length() <= 2000), "超长文本应截断");
            return new com.alibaba.cloud.ai.model.RerankResponse(List.of(
                    com.alibaba.cloud.ai.document.DocumentWithScore.builder()
                            .withDocument(docs.get(1))
                            .withScore(0.9)
                            .build(),
                    com.alibaba.cloud.ai.document.DocumentWithScore.builder()
                            .withDocument(docs.get(0))
                            .withScore(0.4)
                            .build()));
        });

        List<HybridRetriever.Hit> hits = List.of(
                new HybridRetriever.Hit(blank, 0.1, "vector"),
                new HybridRetriever.Hit(longDoc, 0.5, "both"),
                new HybridRetriever.Hit(shortDoc, 0.4, "bm25"));
        @SuppressWarnings("unchecked")
        List<HybridRetriever.Hit> out = ReflectionTestUtils.invokeMethod(service, "maybeRerank", "问题", hits);

        assertNotNull(out);
        assertEquals(2, out.size());
        assertEquals("short.pdf", out.get(0).document().getMetadata().get("filename"));
        assertEquals("long.pdf", out.get(1).document().getMetadata().get("filename"));
        assertEquals(5000, out.get(1).document().getText().length(), "应返回未截断的原始文档");
        assertEquals("both", out.get(1).source(), "保留原始检索来源");
        assertEquals(0.9, out.get(0).rrfScore(), 0.001);
    }

    @Test
    @DisplayName("Rerank 超时：快速退回 RRF 排序，不把请求拖住")
    void rerankTimeoutFallsBackToRrf() {
        com.alibaba.cloud.ai.model.RerankModel model = mock(com.alibaba.cloud.ai.model.RerankModel.class);
        when(rerankProvider.getIfAvailable()).thenReturn(model);
        when(model.call(any(com.alibaba.cloud.ai.model.RerankRequest.class))).thenAnswer(inv -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new com.alibaba.cloud.ai.model.RerankResponse(List.of());
        });
        ReflectionTestUtils.setField(service, "rerankTimeoutSeconds", 1L);
        List<HybridRetriever.Hit> hits = List.of(
                new HybridRetriever.Hit(new Document("a", Map.of("filename", "a.pdf")), 0.5, "vector"),
                new HybridRetriever.Hit(new Document("b", Map.of("filename", "b.pdf")), 0.4, "bm25"));

        long t0 = System.currentTimeMillis();
        @SuppressWarnings("unchecked")
        List<HybridRetriever.Hit> out = ReflectionTestUtils.invokeMethod(service, "maybeRerank", "问题", hits);
        long elapsed = System.currentTimeMillis() - t0;

        assertNotNull(out);
        assertEquals(2, out.size());
        assertEquals("a.pdf", out.get(0).document().getMetadata().get("filename"));
        assertTrue(elapsed < 2500, "超时后应快速降级，实际耗时 " + elapsed + "ms");
    }

    @Test
    @DisplayName("status 返回配置与能力状态")
    void status() {
        Map<String, Object> s = service.status();
        assertEquals(Boolean.TRUE, s.get("parentChildEnabled"));
        assertEquals(Boolean.FALSE, s.get("queryRewriteEnabled"));
        assertEquals("dashscope", s.get("provider"));
    }
}
