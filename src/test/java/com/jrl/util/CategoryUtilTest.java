package com.jrl.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CategoryUtilTest {

    @Test
    @DisplayName("空值归入默认分类，合法中英文分类原样保留")
    void normalize() {
        assertEquals("通用", CategoryUtil.normalize(null));
        assertEquals("通用", CategoryUtil.normalize("  "));
        assertEquals("养护手册", CategoryUtil.normalize(" 养护手册 "));
        assertEquals("policy_2026-a", CategoryUtil.normalize("policy_2026-a"));
    }

    @Test
    @DisplayName("含引号/空格等不安全字符的分类被拒绝")
    void rejectUnsafe() {
        assertThrows(IllegalArgumentException.class, () -> CategoryUtil.normalize("a'b"));
        assertThrows(IllegalArgumentException.class, () -> CategoryUtil.normalize("a b"));
        assertThrows(IllegalArgumentException.class, () -> CategoryUtil.normalize("x".repeat(21)));
    }

    @Test
    @DisplayName("分类列表去重并忽略空值")
    void normalizeList() {
        List<String> list = CategoryUtil.normalizeList(Arrays.asList("养护", "养护", null, " ", "制度"));
        assertEquals(List.of("养护", "制度"), list);
        assertTrue(CategoryUtil.normalizeList(null).isEmpty());
    }
}