package com.jrl.rag2;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DocumentRegistryTest {

    private DocumentRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new DocumentRegistry(new InMemoryKeyValueStore(), new ObjectMapper());
    }

    @Test
    @DisplayName("登记时写入分类，按分类聚合文档与切片数量")
    void categoriesAggregation() {
        registry.register("o1", "a.pdf", "h1", 3, "养护手册");
        registry.register("o1", "b.pdf", "h2", 5, "养护手册");
        registry.register("o1", "c.txt", "h3", 2, null);
        registry.register("o2", "d.txt", "h4", 1, "制度");

        List<Map<String, Object>> cats = registry.categories("o1");
        assertEquals(2, cats.size());
        Map<String, Object> first = cats.get(0);
        assertEquals("养护手册", first.get("category"));
        assertEquals(2, first.get("documents"));
        assertEquals(8, first.get("chunks"));
        assertEquals("通用", cats.get(1).get("category"));

        assertEquals(3, registry.categories(null).size(), "不传租户时聚合全部");
    }

    @Test
    @DisplayName("文档列表可按分类过滤，老数据缺省归入通用分类")
    void listByCategory() {
        registry.register("o1", "a.pdf", "h1", 3, "养护手册");
        registry.register("o1", "b.pdf", "h2", 5, "制度");

        assertEquals(1, registry.list("o1", "养护手册", 1, 20).get("total"));
        assertEquals(2, registry.list("o1", null, 1, 20).get("total"));
    }

    @Test
    @DisplayName("老记录没有 category 字段时列表补默认分类")
    void legacyRecordDefaultCategory() {
        DocumentRegistry reg = registry;
        // 直接通过 register 的老签名写入默认分类
        reg.register("o1", "old.pdf", "h9", 1);
        @SuppressWarnings("unchecked")
        Map<String, Object> doc =
                ((List<Map<String, Object>>) reg.list("o1", 1, 20).get("documents")).get(0);
        assertEquals("通用", doc.get("category"));
    }
}
