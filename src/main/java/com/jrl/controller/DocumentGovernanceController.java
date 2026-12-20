package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.rag2.Bm25Index;
import com.jrl.rag2.Bm25Persistence;
import com.jrl.rag2.DocumentRegistry;
import com.jrl.service.AdvancedRagService;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 文档治理：列表、单篇删除、重复检测。与现有入库链路并存，不改动rag/advanced。 */
@RestController
@RequestMapping("/rag/docs")
public class DocumentGovernanceController {

    private final DocumentRegistry registry;
    private final VectorStore vectorStore;
    private final Bm25Index bm25Index;
    private final Bm25Persistence bm25Persistence;

    /** 可选：单篇删除后同步清理高级 RAG 的切片去重指纹。 */
    @Autowired(required = false)
    private AdvancedRagService advancedRagService;

    public DocumentGovernanceController(DocumentRegistry registry, VectorStore vectorStore,
                                        Bm25Index bm25Index, Bm25Persistence bm25Persistence) {
        this.registry = registry;
        this.vectorStore = vectorStore;
        this.bm25Index = bm25Index;
        this.bm25Persistence = bm25Persistence;
    }

    @GetMapping
    public Result<Map<String, Object>> list(
            @RequestParam(required = false) String organId,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 1 || size < 1 || size > 100) {
            return Result.badRequest("page 从 1 开始，size 范围 1~100");
        }
        return Result.success(registry.list(organId, category, page, size));
    }

    /** 删除单篇：先删向量库切片（按 filename+tenant 过滤），再清元数据并重建 BM25 快照。 */
    @DeleteMapping
    public Result<Map<String, Object>> delete(
            @RequestParam String docId,
            @RequestParam(required = false) String organId) {
        Map<String, Object> meta = registry.get(docId).orElse(null);
        if (meta == null) {
            return Result.notFound("文档不存在");
        }
        String tenant = String.valueOf(meta.get("tenant"));
        String filename = String.valueOf(meta.get("filename"));
        Object catObj = meta.get("category");
        String category = (catObj == null || String.valueOf(catObj).isBlank()) ? null : String.valueOf(catObj);
        String filter = "organId == '" + escape(tenant) + "' && filename == '" + escape(filename) + "'";
        if (category != null) {
            filter += " && category == '" + escape(category) + "'";
        }
        try {
            vectorStore.delete(new org.springframework.ai.vectorstore.filter.FilterExpressionTextParser().parse(filter));
        } catch (Exception e) {
            return Result.error("删除向量切片失败：" + e.getMessage());
        }
        registry.unregister(docId);
        // 只移除该文档对应的 BM25 条目，避免误伤同租户其他文档
        int removedBm25 = category == null
                ? bm25Index.removeByFilename(tenant, filename)
                : bm25Index.removeByFilenameAndCategory(tenant, filename, category);
        bm25Persistence.save(tenant);
        if (advancedRagService != null) {
            if (category != null) {
                advancedRagService.clearEmbeddingDedupe(tenant, category);
            } else {
                advancedRagService.clearEmbeddingDedupe(tenant);
            }
        }
        return Result.success(Map.of("deleted", docId, "filename", filename, "bm25Removed", removedBm25));
    }

    private static String escape(String value) {
        return value.replace("'", "\\'");
    }
}
