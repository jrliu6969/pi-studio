package com.jrl.rag2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * RAG 2.0 质量评估：读取 eval-set.json，在固定语料上对比「纯向量」与「混合检索」的召回率。
 *
 * <p>向量检索在此用关键词包含做确定性 mock 代理（不连真实向量库、不烧额度）；BM25 用真实实现。
 * 目的不是证明绝对精度，而是验证混合检索对专有名词/短查询的召回不劣于单路，并输出可对比的指标。</p>
 */
class Rag2EvalTest {

    /** 固定语料：每条含一个植物关键词及其养护信息。 */
    private static final List<String> CORPUS = List.of(
            "月季的养护：喜阳光充足，勤浇水，定期修剪残花。",
            "君子兰的养护：半阴环境，土壤干透再浇水，花期在冬春。君子兰无毒，适合家庭。",
            "发财树的养护：耐旱，少浇水，喜散射光。发财树汁液有轻微毒性，避免误食。",
            "绿萝的养护：耐阴，适合室内水培，保持土壤湿润。",
            "多肉植物的光照需求：喜强光，控水，避免徒长。",
            "杜鹃花的病害防治：易得黑斑病，注意通风，及时摘除病叶。",
            "玫瑰与月季的区别：玫瑰叶片有皱褶，月季叶片光滑，二者都可盆栽观赏。",
            "牡丹的花期在四月到五月，喜凉爽，开花前需充足磷肥。",
            "兰花的施肥方法：薄肥勤施，生长期每月一次复合肥，冬季停肥。",
            "仙人掌需水量极少，土壤干透后少量浇水，冬季控水休眠。",
            "吊兰可以水培，也可土培，适合室内半阴环境，净化空气。",
            "荷花冬季保养：剪去枯叶，保持盆土湿润，防止冻伤根茎。",
            "菊花一般在秋季九月到十一月开花，需充足光照和通风。",
            "土壤酸碱度调节：酸性土可加硫磺粉，碱性土可加硫酸亚铁。",
            "病虫害防治用药建议：选用低毒农药交替使用，遵守安全间隔期。",
            "报销流程材料：发票原件、报销单、审批记录，财务审核后付款。",
            "发票规范要求：抬头准确、税号完整、内容真实，禁止虚开。",
            "合同审批期限：普通合同三个工作日内完成，重大合同五个工作日。");

    private VectorStore vectorStore;
    private Bm25Index bm25;
    private HybridRetriever retriever;
    private List<EvalCase> cases;

    private record EvalCase(String id, String question, String expectKeyword) {}

    @BeforeEach
    void setUp() throws Exception {
        // 读取评估集
        ObjectMapper mapper = new ObjectMapper();
        InputStream in = getClass().getClassLoader().getResourceAsStream("rag2-eval-set.json");
        assertNotNull(in, "评估集 rag2-eval-set.json 应存在于 test resources");
        JsonNode root = mapper.readTree(in);
        cases = new ArrayList<>();
        for (JsonNode n : root.get("cases")) {
            cases.add(new EvalCase(
                    n.get("id").asText(),
                    n.get("question").asText(),
                    n.get("expectKeyword").asText()));
        }

        // mock 向量检索：按问题中包含的语料关键词做确定性召回（代理真实向量相似度）
        vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenAnswer(inv -> {
            SearchRequest req = inv.getArgument(0);
            String q = req.getQuery();
            return CORPUS.stream()
                    .filter(doc -> containsAnyKeyword(doc, q))
                    .map(doc -> new Document(doc, Map.of("filename", "corpus.txt")))
                    .limit(8)
                    .toList();
        });

        bm25 = new Bm25Index();
        for (int i = 0; i < CORPUS.size(); i++) {
            bm25.add("eval", "d" + i, CORPUS.get(i), new Document(CORPUS.get(i), Map.of("filename", "corpus.txt")));
        }
        retriever = new HybridRetriever(vectorStore, bm25);
        ReflectionTestUtils.setField(retriever, "vectorTopK", 8);
        ReflectionTestUtils.setField(retriever, "bm25TopK", 8);
        ReflectionTestUtils.setField(retriever, "fuseTopK", 8);
        ReflectionTestUtils.setField(retriever, "similarityThreshold", 0.0);
    }

    @Test
    @DisplayName("混合检索召回率不低于纯向量，并输出评估指标")
    void hybridRecallNotWorseThanVector() {
        int vectorHit = 0;
        int hybridHit = 0;
        StringBuilder table = new StringBuilder("\n[id] 问题 | 期望词 | 向量 | 混合\n");

        for (EvalCase c : cases) {
            Map<String, Integer> vec = new HashMap<>();
            for (Document d : vectorStore.similaritySearch(SearchRequest.builder()
                    .query(c.question())
                    .topK(8)
                    .similarityThreshold(0.0)
                    .build())) {
                vec.put(d.getText(), 1);
            }
            boolean vHit = vec.keySet().stream().anyMatch(t -> t.contains(c.expectKeyword()));
            if (vHit) {
                vectorHit++;
            }

            List<HybridRetriever.Hit> hybrid = retriever.retrieve(c.question(), "eval");
            boolean hHit = hybrid.stream().anyMatch(h -> h.document().getText().contains(c.expectKeyword()));
            if (hHit) {
                hybridHit++;
            }
            table.append("[")
                    .append(c.id())
                    .append("] ")
                    .append(c.question())
                    .append(" | ")
                    .append(c.expectKeyword())
                    .append(" | ")
                    .append(vHit ? "✓" : "✗")
                    .append(" | ")
                    .append(hHit ? "✓" : "✗")
                    .append("\n");
        }

        double vRecall = vectorHit * 1.0 / cases.size();
        double hRecall = hybridHit * 1.0 / cases.size();
        System.out.println("=== RAG2 质量评估（纯 mock）===");
        System.out.println(table);
        System.out.printf("纯向量召回率=%.0f%%  混合召回率=%.0f%%  样本数=%d%n", vRecall * 100, hRecall * 100, cases.size());

        assertFalse(cases.isEmpty());
        assertTrue(hybridHit >= vectorHit, "混合检索召回数应不低于纯向量：vector=" + vectorHit + ", hybrid=" + hybridHit);
        assertTrue(hRecall >= 0.5, "混合检索在该评估集上召回率应至少 50%");
    }

    /** 代理用：问题是否包含某语料条目的植物关键词。 */
    private boolean containsAnyKeyword(String doc, String question) {
        List<String> keywords = List.of(
                "月季", "君子兰", "发财树", "绿萝", "多肉", "杜鹃", "浇水", "有毒", "光照", "病害", "玫瑰", "牡丹", "施肥", "仙人掌", "吊兰", "荷花", "菊花",
                "土壤", "农药", "报销", "发票", "合同");
        return keywords.stream().anyMatch(k -> doc.contains(k) && question.contains(k));
    }
}
