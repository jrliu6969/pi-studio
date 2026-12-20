package com.jrl.rag2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * BM25 索引持久化：把租户索引序列化进 KeyValueStore，启动时自动恢复。
 *
 * <p>索引快照存储在 MySQL（kv_store 的 bm25 命名空间），重启自动恢复，无需再手工调用 /rag/v2/reindex。
 * 序列化用 Jackson（项目已有），Document 只保留 id/text/metadata 三个必要字段。
 */
@Component
public class Bm25Persistence {

    private static final Logger logger = LoggerFactory.getLogger(Bm25Persistence.class);
    private static final String NS = "bm25";

    private final Bm25Index index;
    private final KeyValueStore store;
    private final ObjectMapper mapper;

    public Bm25Persistence(Bm25Index index, KeyValueStore store, ObjectMapper mapper) {
        this.index = index;
        this.store = store;
        this.mapper = mapper;
    }

    @PostConstruct
    public void restore() {
        Map<String, String> entries = store.entries(NS);
        if (entries.isEmpty()) {
            return;
        }
        int restored = 0;
        for (Map.Entry<String, String> e : entries.entrySet()) {
            try {
                TenantSnapshot snap = mapper.readValue(e.getValue(), TenantSnapshot.class);
                if (snap.documents() != null) {
                    for (TenantSnapshot.DocEntry d : snap.documents()) {
                        index.add(snap.tenant(), d.docId(), d.text(), toDocument(d));
                    }
                }
                if (snap.parents() != null) {
                    for (TenantSnapshot.DocEntry d : snap.parents()) {
                        index.addParent(snap.tenant(), d.docId(), toDocument(d));
                    }
                }
                restored++;
            } catch (Exception ex) {
                logger.warn("[BM25索引] 租户 {} 的快照解析失败，跳过：{}", e.getKey(), ex.getMessage());
            }
        }
        if (restored > 0) {
            logger.info("[BM25索引] 从持久化存储恢复 {} 个租户索引", restored);
        }
    }

    private static Document toDocument(TenantSnapshot.DocEntry d) {
        Document.Builder builder = Document.builder()
                .id(d.docId())
                .text(d.text() == null ? "" : d.text());
        if (d.metadata() != null && !d.metadata().isEmpty()) {
            builder.metadata(d.metadata());
        }
        return builder.build();
    }

    /** 保存某租户索引快照；由 Rag2Service 在入库后立即调用。 */
    public void save(String tenant) {
        String t = tenant == null || tenant.isBlank() ? "__default__" : tenant;
        try {
            TenantSnapshot snapshot = index.snapshot(t);
            store.put(NS, t, mapper.writeValueAsString(snapshot));
        } catch (Exception e) {
            logger.warn("[BM25索引] 租户 {} 索引持久化失败（检索仍可用）：{}", t, e.getMessage());
        }
    }

    /** 删除某租户持久化索引。 */
    public void remove(String tenant) {
        String t = tenant == null || tenant.isBlank() ? "__default__" : tenant;
        store.delete(NS, t);
    }

    /** 快照 DTO：tenant + 可检索文档列表 + 父切片列表（只存 id/text/metadata）。 */
    public record TenantSnapshot(String tenant, List<DocEntry> documents, List<DocEntry> parents) {
        public record DocEntry(String docId, String text, Map<String, Object> metadata) {}
    }
}
