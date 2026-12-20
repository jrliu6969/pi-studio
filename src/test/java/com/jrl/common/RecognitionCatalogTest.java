package com.jrl.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 识别领域与细化分支目录测试：完整性、别名解析、提示词约束。 */
class RecognitionCatalogTest {

    @Test
    @DisplayName("三大领域存在且分支数量充足")
    void domainsAndBranches() {
        assertEquals(3, RecognitionCatalog.DOMAINS.size());
        assertTrue(RecognitionCatalog.findDomain("flower").isPresent());
        assertTrue(RecognitionCatalog.findDomain("animal").isPresent());
        assertTrue(RecognitionCatalog.findDomain("object").isPresent());
        int total = RecognitionCatalog.DOMAINS.stream()
                .mapToInt(d -> d.branches().size())
                .sum();
        assertTrue(total >= 30, "细化分支应不少于 30 个，实际=" + total);
    }

    @Test
    @DisplayName("领域支持中文/别名宽松解析")
    void domainAliases() {
        assertEquals("flower", RecognitionCatalog.findDomain("花卉").orElseThrow().key());
        assertEquals("flower", RecognitionCatalog.findDomain("植物").orElseThrow().key());
        assertEquals("animal", RecognitionCatalog.findDomain("宠物").orElseThrow().key());
        assertEquals("object", RecognitionCatalog.findDomain("物品").orElseThrow().key());
        assertTrue(RecognitionCatalog.findDomain("unknown").isEmpty());
    }

    @Test
    @DisplayName("分支支持 key、中文标签与空值默认分支")
    void branchResolution() {
        RecognitionCatalog.Domain animal =
                RecognitionCatalog.findDomain("animal").orElseThrow();
        assertEquals(
                "cat_breed",
                RecognitionCatalog.findBranch(animal, "cat_breed").orElseThrow().key());
        assertEquals(
                "cat_breed",
                RecognitionCatalog.findBranch(animal, "猫咪品种识别").orElseThrow().key());
        assertEquals(
                animal.branches().get(0).key(),
                RecognitionCatalog.findBranch(animal, null).orElseThrow().key());
        assertTrue(RecognitionCatalog.findBranch(animal, "not_exists").isEmpty());
    }

    @Test
    @DisplayName("分支 key 在各领域内唯一，提示词与默认问题非空且要求 JSON")
    void catalogIntegrity() {
        for (RecognitionCatalog.Domain d : RecognitionCatalog.DOMAINS) {
            Set<String> keys = new HashSet<>();
            for (RecognitionCatalog.Branch b : d.branches()) {
                assertTrue(keys.add(b.key()), "重复分支 key: " + d.key() + "/" + b.key());
                assertFalse(b.label().isBlank());
                assertFalse(b.defaultQuestion().isBlank());
                assertFalse(b.systemPrompt().isBlank());
                assertTrue(b.systemPrompt().contains("JSON"), "分支提示词应要求 JSON 输出: " + b.key());
            }
        }
    }

    @Test
    @DisplayName("catalogView 不暴露完整 systemPrompt 且含分支信息")
    void catalogView() {
        var view = RecognitionCatalog.catalogView();
        assertEquals(3, view.size());
        @SuppressWarnings("unchecked")
        var branches =
                (java.util.List<java.util.Map<String, Object>>) view.get(0).get("branches");
        assertFalse(branches.isEmpty());
        assertTrue(branches.get(0).containsKey("key"));
        assertTrue(branches.get(0).containsKey("label"));
        assertTrue(branches.get(0).containsKey("defaultQuestion"));
        assertFalse(branches.get(0).containsKey("systemPrompt"));
    }
}
