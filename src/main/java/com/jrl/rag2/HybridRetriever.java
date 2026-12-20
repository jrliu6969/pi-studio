package com.jrl.rag2;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.jrl.util.CategoryUtil;
import com.jrl.util.HashUtil;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 混合检索：向量语义召回 + BM25 关键词召回，用 RRF（Reciprocal Rank Fusion）融合。
 *
 * <p>RRF 不依赖两路分数的量纲，只看排名：score(d) = Σ 1/(k + rank_i(d))，k 通常取 60。
 * 任一路不可用时自动降级为另一路，保证功能不中断。</p>
 */
@Component
public class HybridRetriever {

    private static final Logger logger = LoggerFactory.getLogger(HybridRetriever.class);
    private static final int RRF_K = 60;

    private final VectorStore vectorStore;
    private final Bm25Index bm25Index;

    @Value("${app.rag2.vector-topk:12}")
    private int vectorTopK;

    @Value("${app.rag2.bm25-topk:12}")
    private int bm25TopK;

    @Value("${app.rag2.fuse-topk:8}")
    private int fuseTopK;

    @Value("${app.rag2.similarity-threshold:0.35}")
    private double similarityThreshold;

    public HybridRetriever(VectorStore vectorStore, Bm25Index bm25Index) {
        this.vectorStore = vectorStore;
        this.bm25Index = bm25Index;
    }

    /** 融合结果条目：文档 + RRF 分数 + 命中来源（vector/bm25/both）。 */
    public record Hit(Document document, double rrfScore, String source) {
    }

    /**
     * 执行混合检索。tenant 为空不附加过滤；BM25 索引为空时退化为纯向量。
     */
    public List<Hit> retrieve(String query, String tenant) {
        return retrieve(query, tenant, null);
    }

    /**
     * 执行混合检索，并可按资料分类过滤（categories 为空表示不限制分类）。
     */
    public List<Hit> retrieve(String query, String tenant, List<String> categories) {
        String safeTenant = (tenant == null || tenant.isBlank()) ? "" : tenant.trim();
        List<String> safeCategories = CategoryUtil.normalizeList(categories);

        // ① 向量召回
        List<Document> vectorDocs = List.of();
        try {
            SearchRequest.Builder b = SearchRequest.builder()
                    .query(query).topK(vectorTopK).similarityThreshold(similarityThreshold);
            Filter.Expression filterExpr = buildFilter(safeTenant, safeCategories);
            if (filterExpr != null) {
                b.filterExpression(filterExpr);
            }
            vectorDocs = vectorStore.similaritySearch(b.build());
        } catch (Exception e) {
            logger.warn("[RAG2] 向量召回失败，降级为 BM25: {}", e.getMessage());
        }
        if (vectorDocs == null) {
            vectorDocs = List.of();
        }

        // ② BM25 召回
        List<Bm25Index.ScoredDoc> bm25Docs = List.of();
        if (bm25Index.size(safeTenant) > 0) {
            try {
                bm25Docs = bm25Index.search(safeTenant, query, bm25TopK);
            } catch (Exception e) {
                logger.warn("[RAG2] BM25 召回失败，降级为向量: {}", e.getMessage());
            }
        }

        // ③ RRF 融合：以文档 id 为键（向量文档 id 优先，BM25 用 docId 回查原始文档）
        Map<String, Double> rrf = new HashMap<>();
        Map<String, String> source = new HashMap<>();
        Map<String, Document> docById = new HashMap<>();

        for (int i = 0; i < vectorDocs.size(); i++) {
            Document d = vectorDocs.get(i);
            if (!hasText(d)) {
                continue;
            }
            String id = docId(d);
            rrf.merge(id, 1.0 / (RRF_K + i + 1), Double::sum);
            source.merge(id, "vector", (a, b) -> "both");
            docById.putIfAbsent(id, d);
        }
        for (int i = 0; i < bm25Docs.size(); i++) {
            Bm25Index.ScoredDoc sd = bm25Docs.get(i);
            Document d = bm25Index.document(safeTenant, sd.docId());
            if (!hasText(d)) {
                continue;
            }
            if (!safeCategories.isEmpty() && !safeCategories.contains(categoryOf(d))) {
                continue;
            }
            String id = docId(d);
            rrf.merge(id, 1.0 / (RRF_K + i + 1), Double::sum);
            source.merge(id, "bm25", (a, b) -> "both");
            docById.putIfAbsent(id, d);
        }

        List<Hit> hits = rrf.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(fuseTopK)
                .map(e -> new Hit(docById.get(e.getKey()), e.getValue(), source.get(e.getKey())))
                .filter(h -> h.document() != null)
                .toList();

        logger.info("[RAG2] 混合检索 向量={} BM25={} 融合={} 租户={}",
                vectorDocs.size(), bm25Docs.size(), hits.size(), safeTenant);
        return hits;
    }

    private Filter.Expression buildFilter(String tenant, List<String> categories) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op op = null;
        if (tenant != null && !tenant.isBlank()) {
            op = b.eq("organId", tenant);
        }
        if (!categories.isEmpty()) {
            FilterExpressionBuilder.Op catOp = categories.size() == 1
                    ? b.eq("category", categories.get(0))
                    : b.in("category", new ArrayList<Object>(categories));
            op = op == null ? catOp : b.and(op, catOp);
        }
        return op == null ? null : op.build();
    }

    private static String categoryOf(Document d) {
        Object c = d.getMetadata() == null ? null : d.getMetadata().get("category");
        return c == null || String.valueOf(c).isBlank() ? CategoryUtil.DEFAULT : String.valueOf(c);
    }

    private static boolean hasText(Document d) {
        return d != null && d.getText() != null && !d.getText().isBlank();
    }

    private String docId(Document d) {
        if (d.getId() != null) {
            return d.getId();
        }
        Object fn = d.getMetadata().get("filename");
        String base = fn == null ? "" : String.valueOf(fn);
        return base + "|" + HashUtil.sha256(d.getText());
    }
}
