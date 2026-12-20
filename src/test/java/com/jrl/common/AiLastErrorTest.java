package com.jrl.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** AiLastError 纯单元测试：近期永久性错误的时间窗口判定。 */
class AiLastErrorTest {

    @BeforeEach
    @AfterEach
    void clean() {
        AiLastError.clear();
    }

    @Test
    @DisplayName("初始无记录")
    void empty() {
        assertNull(AiLastError.recentPermanentWithin(5000));
    }

    @Test
    @DisplayName("刚记录的永久错误可读出")
    void recent() {
        AiLastError.recordPermanent("InvalidApiKey", System.currentTimeMillis());
        assertEquals("InvalidApiKey", AiLastError.recentPermanentWithin(5000));
    }

    @Test
    @DisplayName("超出时间窗口返回 null")
    void expired() {
        AiLastError.recordPermanent("old-error", System.currentTimeMillis() - 10_000);
        assertNull(AiLastError.recentPermanentWithin(5000));
    }

    @Test
    @DisplayName("clear 后不可读")
    void cleared() {
        AiLastError.recordPermanent("x", System.currentTimeMillis());
        AiLastError.clear();
        assertNull(AiLastError.recentPermanentWithin(5000));
    }

    @Test
    @DisplayName("时间窗口语义：窗口越大越容易命中")
    void windowSemantics() {
        AiLastError.recordPermanent("edge", System.currentTimeMillis() - 500);
        assertNull(AiLastError.recentPermanentWithin(100), "记录早于窗口，应失效");
        assertEquals("edge", AiLastError.recentPermanentWithin(2000), "记录在窗口内，应可读");
    }
}
