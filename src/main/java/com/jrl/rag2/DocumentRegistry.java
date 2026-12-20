package com.jrl.rag2;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import com.jrl.util.CategoryUtil;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 文档注册表：记录已入库文档的元数据（文件名/租户/内容哈希/切片数/时间），
 * 支持单篇删除、列表分页、重复上传检测。元数据落在 KeyValueStore（MySQL）。
 */
@Component
public class DocumentRegistry {

    private static final String NS = "documents";
    private static final String HASH_NS = "document_hashes";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final KeyValueStore store;
    private final ObjectMapper mapper;

    public DocumentRegistry(KeyValueStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    /** 入库成功后登记；返回文档 id。 */
    public String register(String tenant, String filename, String contentHash, int chunkCount) {
        return register(tenant, filename, contentHash, chunkCount, null);
    }

    /** 入库成功后登记（带资料分类）；返回文档 id。 */
    public String register(String tenant, String filename, String contentHash, int chunkCount, String category) {
        String docId = hash(tenant + "|" + filename + "|" + contentHash);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("docId", docId);
        meta.put("tenant", tenant == null || tenant.isBlank() ? "__default__" : tenant);
        meta.put("filename", filename);
        meta.put("category", CategoryUtil.normalize(category));
        meta.put("contentHash", contentHash);
        meta.put("chunkCount", chunkCount);
        meta.put("createdAt", Instant.now().toString());
        try {
            store.put(NS, docId, mapper.writeValueAsString(meta));
            store.put(HASH_NS, tenantKey(tenant, contentHash), docId);
        } catch (Exception e) {
            throw new IllegalStateException("登记文档元数据失败", e);
        }
        return docId;
    }

    /** 检测同一租户下相同内容是否已入库；返回已有文档 id 或 null。 */
    public String findDuplicate(String tenant, String contentHash) {
        return store.get(HASH_NS, tenantKey(tenant, contentHash)).orElse(null);
    }

    public Optional<Map<String, Object>> get(String docId) {
        return store.get(NS, docId).map(raw -> {
            try {
                return mapper.readValue(raw, MAP_TYPE);
            } catch (Exception e) {
                throw new IllegalStateException("文档元数据解析失败", e);
            }
        });
    }

    /** 分页列出文档，按入库时间倒序。 */
    public Map<String, Object> list(String tenant, int page, int size) {
        return list(tenant, null, page, size);
    }

    /** 分页列出文档，可按资料分类过滤。 */
    public Map<String, Object> list(String tenant, String category, int page, int size) {
        List<Map<String, Object>> all = new ArrayList<>();
        String t = (tenant == null || tenant.isBlank()) ? null : tenant;
        String cat = (category == null || category.isBlank()) ? null : CategoryUtil.normalize(category);
        for (Map.Entry<String, String> e : store.entries(NS).entrySet()) {
            try {
                Map<String, Object> meta = mapper.readValue(e.getValue(), MAP_TYPE);
                String metaTenant = String.valueOf(meta.get("tenant"));
                String metaCategory = categoryOf(meta);
                meta.putIfAbsent("category", metaCategory);
                if ((t == null || t.equals(metaTenant)) && (cat == null || cat.equals(metaCategory))) {
                    all.add(meta);
                }
            } catch (Exception ignored) {
                // 损坏记录跳过，不影响列表
            }
        }
        all.sort(Comparator.comparing(m -> String.valueOf(m.get("createdAt")), Comparator.reverseOrder()));
        int from = Math.max(0, (page - 1) * size);
        int to = Math.min(all.size(), from + size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", all.size());
        result.put("page", page);
        result.put("size", size);
        result.put("documents", from < to ? all.subList(from, to) : List.of());
        return result;
    }

    /** 按分类聚合文档数量与切片数量（tenant 为空表示全部机构）。 */
    public List<Map<String, Object>> categories(String tenant) {
        String t = (tenant == null || tenant.isBlank()) ? null : tenant;
        Map<String, int[]> agg = new LinkedHashMap<>();
        for (String raw : store.entries(NS).values()) {
            try {
                Map<String, Object> meta = mapper.readValue(raw, MAP_TYPE);
                if (t != null && !t.equals(String.valueOf(meta.get("tenant")))) {
                    continue;
                }
                String cat = categoryOf(meta);
                int[] counts = agg.computeIfAbsent(cat, k -> new int[2]);
                counts[0]++;
                counts[1] += meta.get("chunkCount") instanceof Number n ? n.intValue() : 0;
            } catch (Exception ignored) {
                // 损坏记录跳过
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        agg.forEach((cat, counts) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", cat);
            m.put("documents", counts[0]);
            m.put("chunks", counts[1]);
            out.add(m);
        });
        out.sort((a, b) -> {
            int cmp = Integer.compare((Integer) b.get("documents"), (Integer) a.get("documents"));
            return cmp != 0 ? cmp : String.valueOf(a.get("category")).compareTo(String.valueOf(b.get("category")));
        });
        return out;
    }

    private static String categoryOf(Map<String, Object> meta) {
        Object c = meta.get("category");
        return c == null || String.valueOf(c).isBlank() ? CategoryUtil.DEFAULT : String.valueOf(c);
    }

    /** 删除元数据与哈希索引（向量库切片由调用方按 docId 删除）。 */
    public void unregister(String docId) {
        get(docId).ifPresent(meta -> {
            String tenant = String.valueOf(meta.get("tenant"));
            Object hash = meta.get("contentHash");
            if (hash != null) {
                store.delete(HASH_NS, tenantKey(tenant, String.valueOf(hash)));
            }
        });
        store.delete(NS, docId);
    }

    /** 删除租户全部文档元数据。 */
    public int unregisterAll(String tenant) {
        String t = tenant == null || tenant.isBlank() ? "__default__" : tenant;
        int count = 0;
        for (Map.Entry<String, String> e : new LinkedHashMap<>(store.entries(NS)).entrySet()) {
            try {
                Map<String, Object> meta = mapper.readValue(e.getValue(), MAP_TYPE);
                if (t.equals(meta.get("tenant"))) {
                    unregister(e.getKey());
                    count++;
                }
            } catch (Exception ignored) {
            }
        }
        return count;
    }

    public static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("哈希计算失败", e);
        }
    }

    private static String tenantKey(String tenant, String contentHash) {
        return (tenant == null || tenant.isBlank() ? "__default__" : tenant) + "|" + contentHash;
    }
}
