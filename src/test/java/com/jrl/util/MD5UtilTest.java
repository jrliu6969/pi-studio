package com.jrl.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** MD5Util 纯单元测试。 */
class MD5UtilTest {

    @Test
    @DisplayName("已知明文 -> 已知 MD5")
    void knownHash() {
        assertEquals("5d41402abc4b2a76b9719d911017c592",
                MD5Util.getMD5("hello".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("相同内容哈希一致，不同内容哈希不同")
    void consistency() {
        byte[] a = "flower".getBytes(StandardCharsets.UTF_8);
        byte[] b = "flower".getBytes(StandardCharsets.UTF_8);
        byte[] c = "Flower".getBytes(StandardCharsets.UTF_8);
        assertEquals(MD5Util.getMD5(a), MD5Util.getMD5(b));
        assertNotEquals(MD5Util.getMD5(a), MD5Util.getMD5(c));
    }

    @Test
    @DisplayName("固定输出 32 位小写十六进制")
    void format() {
        String hash = MD5Util.getMD5(new byte[0]);
        assertEquals(32, hash.length());
        assertTrue(hash.matches("[0-9a-f]{32}"));
    }
}
