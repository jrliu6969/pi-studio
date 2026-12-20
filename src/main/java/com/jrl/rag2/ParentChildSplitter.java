package com.jrl.rag2;

import com.jrl.util.HashUtil;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

/**
 * 父子切片：同一段文本生成两级切片。
 *
 * <p>子切片较小（约 300 字），用于向量/BM25 命中，精准定位；父切片较大（约 1200 字），
 * 命中任一子切片后取父切片全文喂给模型，避免答案丢失上下文。</p>
 *
 * <p>两级切片都带 parentId / childId / level metadata；父切片也入库，便于命中后回查。
 * 按段落边界优先切分，避免把句子拦腰截断。</p>
 */
@Component
public class ParentChildSplitter {

    public static final String META_PARENT_ID = "parentId";
    public static final String META_CHILD_ID = "childId";
    public static final String META_LEVEL = "chunkLevel";
    public static final String META_FILENAME = "filename";
    public static final String META_PAGE = "page";

    /** 切分结果：父 + 其子列表。 */
    public record Family(Document parent, List<Document> children) {}

    /** 按配置大小切分一篇文档，返回若干父子家族。 */
    public List<Family> split(Document doc, int childSize, int parentSize, int overlap) {
        String text = doc.getText() == null ? "" : doc.getText();
        if (text.isBlank()) {
            return List.of();
        }
        Map<String, Object> baseMeta = new HashMap<>();
        if (doc.getMetadata() != null) {
            doc.getMetadata().forEach((k, v) -> {
                if (k != null && v != null) {
                    baseMeta.put(k, v);
                }
            });
        }
        String filename = String.valueOf(baseMeta.getOrDefault(META_FILENAME, "未知文档"));
        Object pageObj = baseMeta.get("page");
        String page = pageObj == null ? "" : String.valueOf(pageObj);
        String docKey = HashUtil.sha256(text);

        List<Family> families = new ArrayList<>();
        List<String> parents = windowSplit(text, parentSize, overlap);
        int pIdx = 0;
        for (String parentText : parents) {
            if (parentText == null || parentText.isBlank()) {
                continue;
            }
            // Qdrant 点 ID 必须是合法 UUID，使用确定性 nameUUID 保证同一文档重复入库 ID 稳定
            String parentId = UUID.nameUUIDFromBytes((docKey + "-p" + pIdx).getBytes(StandardCharsets.UTF_8))
                    .toString();
            int currentIdx = pIdx++;
            Map<String, Object> pm = new HashMap<>(baseMeta);
            pm.put(META_PARENT_ID, parentId);
            pm.put(META_LEVEL, "parent");
            pm.put(META_FILENAME, filename);
            if (!page.isEmpty()) {
                pm.put(META_PAGE, page);
            }
            Document parent = Document.builder()
                    .id(parentId)
                    .text(parentText)
                    .metadata(pm)
                    .build();

            List<Document> children = new ArrayList<>();
            List<String> childTexts = windowSplit(parentText, childSize, overlap);
            if (childTexts.isEmpty()) {
                childTexts = List.of(parentText);
            }
            int cIdx = 0;
            for (String childText : childTexts) {
                String childId = UUID.nameUUIDFromBytes(
                                (docKey + "-p" + currentIdx + "-c" + cIdx++).getBytes(StandardCharsets.UTF_8))
                        .toString();
                Map<String, Object> cm = new HashMap<>(baseMeta);
                cm.put(META_PARENT_ID, parentId);
                cm.put(META_CHILD_ID, childId);
                cm.put(META_LEVEL, "child");
                cm.put(META_FILENAME, filename);
                if (!page.isEmpty()) {
                    cm.put(META_PAGE, page);
                }
                Document child = Document.builder()
                        .id(childId)
                        .text(childText)
                        .metadata(cm)
                        .build();
                children.add(child);
            }
            families.add(new Family(parent, children));
        }
        return families;
    }

    /** 展开为扁平列表：父 + 所有子，供入库。 */
    public List<Document> flatten(List<Family> families) {
        List<Document> all = new ArrayList<>();
        for (Family f : families) {
            all.add(f.parent());
            all.addAll(f.children());
        }
        return all;
    }

    /** 滑动窗口切分，优先在段落/句号处断开。 */
    private List<String> windowSplit(String text, int size, int overlap) {
        List<String> out = new ArrayList<>();
        int len = text.length();
        if (len <= size) {
            out.add(text);
            return out;
        }
        int start = 0;
        while (start < len) {
            int end = Math.min(start + size, len);
            if (end < len) {
                int breakAt = findBreak(text, start, end);
                if (breakAt > start + size / 2) {
                    end = breakAt;
                }
            }
            out.add(text.substring(start, end).trim());
            if (end >= len) {
                break;
            }
            start = Math.max(start + 1, end - overlap);
        }
        // 重叠窗口可能恰好落在空白区域，空切片绝不能进入向量库（否则 Rerank 会直接报 InvalidParameter）
        out.removeIf(String::isBlank);
        return out;
    }

    /** 在区间后半段找段落或句子边界。 */
    private int findBreak(String text, int from, int to) {
        for (int i = to - 1; i >= from + 10; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '。' || c == '！' || c == '？' || c == '.') {
                return i + 1;
            }
        }
        return -1;
    }
}
