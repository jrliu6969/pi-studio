package com.jrl.rag2;

import com.jrl.util.HashUtil;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

/**
 * 纯 Java BM25 倒排索引（零外部依赖，离线环境可用）。
 *
 * <p>中文没有空格，采用 bigram（相邻两字）近似分词 + 英文/数字按词切分，配合停用词过滤。
 * 这不是真正的中文分词器，但作为向量召回的补充足够，且由 RRF 融合兜底。</p>
 *
 * <p>索引按租户隔离：key = tenant + '|' + docId。入库时同步写入；进程重启后可按租户
 * 从向量库重建（见 rebuild 文档说明）。内存索引，无持久化文件，符合零新增依赖的约束。</p>
 */
@Component
public class Bm25Index {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final ChineseTokenizer tokenizer = new ChineseTokenizer();

    /** tenant -> (docId -> 词频) */
    private final Map<String, Map<String, Map<String, Integer>>> postings = new ConcurrentHashMap<>();
    /** tenant -> 文档长度(词数) */
    private final Map<String, Map<String, Integer>> docLengths = new ConcurrentHashMap<>();
    /** tenant -> (docId -> 原始文档)，用于检索结果回填 Document 与 metadata。 */
    private final Map<String, Map<String, Document>> documents = new ConcurrentHashMap<>();
    /** tenant -> (parentId -> 父切片原文)，只用于命中子切片后回填父切片，不参与 BM25 检索。 */
    private final Map<String, Map<String, Document>> parents = new ConcurrentHashMap<>();

    private static String normalize(String tenant) {
        return tenant == null || tenant.isBlank() ? "__default__" : tenant;
    }

    /** 加入/覆盖一篇文档（tenant 为空时用 __default__）。 */
    public void add(String tenant, String docId, String text) {
        add(tenant, docId, text, null);
    }

    /** 加入文档并保留原始 Document（用于检索结果回填）。 */
    public void add(String tenant, String docId, String text, Document doc) {
        String t = normalize(tenant);
        Map<String, Integer> tf = tokenize(text);
        postings.computeIfAbsent(t, k -> new ConcurrentHashMap<>()).put(docId, tf);
        docLengths
                .computeIfAbsent(t, k -> new ConcurrentHashMap<>())
                .put(docId, tf.values().stream().mapToInt(Integer::intValue).sum());
        if (doc != null) {
            documents.computeIfAbsent(t, k -> new ConcurrentHashMap<>()).put(docId, doc);
        }
    }

    /** 登记父切片，仅用于检索命中子切片后回填全文，不进入 BM25 倒排与排序。 */
    public void addParent(String tenant, String docId, Document doc) {
        if (doc == null) {
            return;
        }
        parents.computeIfAbsent(normalize(tenant), k -> new ConcurrentHashMap<>())
                .put(docId, doc);
    }

    /** 取回父切片。 */
    public Document parent(String tenant, String docId) {
        Map<String, Document> m = parents.get(normalize(tenant));
        return m == null ? null : m.get(docId);
    }

    /** 不区分租户查找父切片（用于未传 organId 的跨租户检索场景）。 */
    public Document findParent(String docId) {
        for (Map<String, Document> m : parents.values()) {
            Document d = m.get(docId);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    /** 批量加入；docId 取 Document.getId()，缺省用 SHA-256 哈希。 */
    public void addAll(String tenant, List<Document> docs) {
        for (Document d : docs) {
            String id = d.getId() != null ? d.getId() : HashUtil.sha256(d.getText());
            add(tenant, id, d.getText(), d);
        }
    }

    /** 按文件名删除某租户下的文档（含子切片与父切片），返回移除的条目数。 */
    public int removeByFilename(String tenant, String filename) {
        return removeByFilenameAndCategory(tenant, filename, null);
    }

    /** 按文件名+分类精确删除（category 为空时只按文件名匹配）。 */
    public int removeByFilenameAndCategory(String tenant, String filename, String category) {
        String t = normalize(tenant);
        int removed = 0;
        Map<String, Document> docs = documents.get(t);
        if (docs != null) {
            List<String> ids = new ArrayList<>();
            for (Map.Entry<String, Document> e : docs.entrySet()) {
                if (matches(e.getValue(), filename, category)) {
                    ids.add(e.getKey());
                }
            }
            Map<String, Map<String, Integer>> post = postings.get(t);
            Map<String, Integer> len = docLengths.get(t);
            for (String id : ids) {
                docs.remove(id);
                if (post != null) post.remove(id);
                if (len != null) len.remove(id);
                removed++;
            }
        }
        Map<String, Document> ps = parents.get(t);
        if (ps != null) {
            int before = ps.size();
            ps.entrySet().removeIf(e -> matches(e.getValue(), filename, category));
            removed += before - ps.size();
        }
        return removed;
    }

    private static boolean matches(Document doc, String filename, String category) {
        if (doc == null || doc.getMetadata() == null || filename == null) {
            return false;
        }
        Object fn = doc.getMetadata().get("filename");
        if (!filename.equals(String.valueOf(fn))) {
            return false;
        }
        if (category == null) {
            return true;
        }
        Object cat = doc.getMetadata().get("category");
        String docCat =
                cat == null || String.valueOf(cat).isBlank() ? com.jrl.util.CategoryUtil.DEFAULT : String.valueOf(cat);
        return category.equals(docCat);
    }

    /** 清空某租户索引；tenant 为空时清空全部。 */
    public void clear(String tenant) {
        if (tenant == null || tenant.isBlank()) {
            postings.clear();
            docLengths.clear();
            documents.clear();
            parents.clear();
        } else {
            postings.remove(tenant);
            docLengths.remove(tenant);
            documents.remove(tenant);
            parents.remove(tenant);
        }
    }

    /** 取回原始文档，供融合阶段构造带分数的 Document。 */
    public Document document(String tenant, String docId) {
        Map<String, Document> m = documents.get(normalize(tenant));
        return m == null ? null : m.get(docId);
    }

    public int size(String tenant) {
        Map<String, Map<String, Integer>> m = postings.get(normalize(tenant));
        return m == null ? 0 : m.size();
    }

    /** 全部租户已索引文档总数（用于状态展示）。 */
    public int totalSize() {
        return postings.values().stream().mapToInt(Map::size).sum();
    }

    /** 导出某租户索引快照（文档 id + 原文 + metadata），供持久化使用。 */
    public Bm25Persistence.TenantSnapshot snapshot(String tenant) {
        String t = normalize(tenant);
        Map<String, Map<String, Integer>> tf = postings.get(t);
        Map<String, Document> docs = documents.get(t);
        java.util.List<Bm25Persistence.TenantSnapshot.DocEntry> entries = new java.util.ArrayList<>();
        if (tf != null) {
            for (String docId : tf.keySet()) {
                Document doc = docs == null ? null : docs.get(docId);
                String text = doc != null && doc.getText() != null ? doc.getText() : docId;
                Map<String, Object> metadata = doc == null ? Map.of() : doc.getMetadata();
                entries.add(new Bm25Persistence.TenantSnapshot.DocEntry(docId, text, metadata));
            }
        }
        java.util.List<Bm25Persistence.TenantSnapshot.DocEntry> parentEntries = new java.util.ArrayList<>();
        Map<String, Document> ps = parents.get(t);
        if (ps != null) {
            for (Map.Entry<String, Document> e : ps.entrySet()) {
                Document doc = e.getValue();
                String text = doc != null && doc.getText() != null ? doc.getText() : "";
                Map<String, Object> metadata = doc == null ? Map.of() : doc.getMetadata();
                parentEntries.add(new Bm25Persistence.TenantSnapshot.DocEntry(e.getKey(), text, metadata));
            }
        }
        return new Bm25Persistence.TenantSnapshot(t, entries, parentEntries);
    }

    /**
     * BM25 检索，返回 (docId, score) 按分数降序，最多 topK。
     */
    public List<ScoredDoc> search(String tenant, String query, int topK) {
        String t = normalize(tenant);
        Map<String, Map<String, Integer>> tenantPostings = postings.get(t);
        Map<String, Integer> lengths = docLengths.get(t);
        if (tenantPostings == null || tenantPostings.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> queryTf = tokenize(query);
        if (queryTf.isEmpty()) {
            return List.of();
        }
        Map<String, Double> scores = new HashMap<>();
        double avgdl =
                lengths.values().stream().mapToInt(Integer::intValue).average().orElse(1.0);
        int n = tenantPostings.size();

        for (String term : queryTf.keySet()) {
            int df = 0;
            for (Map<String, Integer> tf : tenantPostings.values()) {
                if (tf.containsKey(term)) {
                    df++;
                }
            }
            if (df == 0) {
                continue;
            }
            double idf = Math.log(1.0 + (n - df + 0.5) / (df + 0.5));
            for (Map.Entry<String, Map<String, Integer>> e : tenantPostings.entrySet()) {
                String docId = e.getKey();
                Integer freq = e.getValue().get(term);
                if (freq == null) {
                    continue;
                }
                int dl = lengths.getOrDefault(docId, 0);
                double denom = freq + K1 * (1 - B + B * dl / Math.max(avgdl, 1e-6));
                double s = idf * (freq * (K1 + 1)) / Math.max(denom, 1e-6);
                scores.merge(docId, s, Double::sum);
            }
        }
        return scores.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(topK)
                .map(e -> new ScoredDoc(e.getKey(), e.getValue()))
                .toList();
    }

    /** 分词委托给中文分词器（词典最大匹配 + bigram 兜底）；包可见以兼容既有测试。 */
    Map<String, Integer> tokenize(String text) {
        return tokenizer.tokenize(text);
    }

    /** BM25 检索结果条目。 */
    public record ScoredDoc(String docId, double score) {}
}
