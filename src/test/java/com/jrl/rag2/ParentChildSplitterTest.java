package com.jrl.rag2;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 父子切片测试：层级 metadata、父子覆盖关系、短文本不切。 */
class ParentChildSplitterTest {

    private ParentChildSplitter splitter;

    @BeforeEach
    void setUp() {
        splitter = new ParentChildSplitter();
    }

    private String longText(int repeat) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < repeat; i++) {
            sb.append("月季的养护方法第").append(i).append("段：喜阳光，勤浇水，定期修剪。\n");
        }
        return sb.toString();
    }

    @Test
    @DisplayName("长文档生成父子，子切片带 parentId 指向父")
    void splitHierarchy() {
        Document doc = new Document(longText(20), Map.of("filename", "book.txt"));
        List<ParentChildSplitter.Family> families = splitter.split(doc, 100, 300, 20);
        assertFalse(families.isEmpty());
        ParentChildSplitter.Family f = families.get(0);
        assertEquals("parent", f.parent().getMetadata().get(ParentChildSplitter.META_LEVEL));
        assertFalse(f.children().isEmpty());
        for (Document c : f.children()) {
            assertEquals("child", c.getMetadata().get(ParentChildSplitter.META_LEVEL));
            assertEquals(f.parent().getId(), c.getMetadata().get(ParentChildSplitter.META_PARENT_ID));
        }
    }

    @Test
    @DisplayName("父子总量 = flatten 数量")
    void flattenCount() {
        Document doc = new Document(longText(10), Map.of());
        List<ParentChildSplitter.Family> families = splitter.split(doc, 80, 200, 20);
        List<Document> flat = splitter.flatten(families);
        int expected = families.stream().mapToInt(f -> 1 + f.children().size()).sum();
        assertEquals(expected, flat.size());
    }

    @Test
    @DisplayName("空文本不产生切片")
    void emptyText() {
        assertTrue(splitter.split(new Document("  ", Map.of()), 100, 300, 20).isEmpty());
    }

    @Test
    @DisplayName("含大段空白/换行的文本不产生空切片（避免 Rerank 400 InvalidParameter）")
    void noBlankChunks() {
        String text = "A".repeat(30) + " ".repeat(120) + "B".repeat(30) + "\n".repeat(120) + "C".repeat(30);
        Document doc = new Document(text, Map.of("filename", "blank.txt"));
        List<ParentChildSplitter.Family> families = splitter.split(doc, 40, 120, 20);
        List<Document> flat = splitter.flatten(families);
        assertFalse(flat.isEmpty());
        for (Document d : flat) {
            assertNotNull(d.getText());
            assertFalse(d.getText().isBlank(), "出现空切片，会导致 Rerank 拒绝请求");
        }
    }

    @Test
    @DisplayName("父子切片 ID 均为合法 UUID，满足 Qdrant 点 ID 约束")
    void idsAreUuid() {
        Document doc = new Document(longText(20), Map.of("filename", "book.txt"));
        List<ParentChildSplitter.Family> families = splitter.split(doc, 100, 300, 20);
        assertFalse(families.isEmpty());
        for (ParentChildSplitter.Family f : families) {
            assertDoesNotThrow(() -> java.util.UUID.fromString(f.parent().getId()));
            for (Document c : f.children()) {
                assertDoesNotThrow(() -> java.util.UUID.fromString(c.getId()));
                assertEquals(f.parent().getId(), c.getMetadata().get(ParentChildSplitter.META_PARENT_ID));
            }
        }
    }
}
