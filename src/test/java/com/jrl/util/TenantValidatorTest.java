package com.jrl.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** TenantValidator 纯单元测试：机构 ID 白名单，防止过滤表达式注入。 */
class TenantValidatorTest {

    @Test
    @DisplayName("合法 ID：字母/数字/下划线/短横线，1-64 位")
    void validate_legal() {
        assertEquals("org_1", TenantValidator.validate("org_1"));
        assertEquals("abc-123_XYZ", TenantValidator.validate("abc-123_XYZ"));
        assertEquals("a", TenantValidator.validate("a"));
        String max = "a".repeat(64);
        assertEquals(max, TenantValidator.validate(max));
    }

    @Test
    @DisplayName("非法 ID：含空格/引号/注入字符")
    void validate_illegal() {
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate("org 1"));
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate("org'or'1'='1"));
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate("org_1) || true"));
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate("中文"));
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate("a".repeat(65)));
    }

    @Test
    @DisplayName("null 与超长均被拒绝")
    void validate_nullAndEmpty() {
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate(null));
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validate(""));
    }

    @Test
    @DisplayName("validateOrEmpty：null/空白 -> 空串")
    void validateOrEmpty_blank() {
        assertEquals("", TenantValidator.validateOrEmpty(null));
        assertEquals("", TenantValidator.validateOrEmpty("   "));
    }

    @Test
    @DisplayName("validateOrEmpty：合法值会 trim 后返回")
    void validateOrEmpty_trim() {
        assertEquals("org_1", TenantValidator.validateOrEmpty("  org_1  "));
    }

    @Test
    @DisplayName("validateOrEmpty：非法值同样抛异常")
    void validateOrEmpty_illegal() {
        assertThrows(IllegalArgumentException.class, () -> TenantValidator.validateOrEmpty("bad id"));
    }
}
