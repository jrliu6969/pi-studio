package com.jrl.observability;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.common.AiCallException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AiUsageMeterTest {

    private AiUsageMeter meter;

    @BeforeEach
    void setUp() {
        meter = new AiUsageMeter();
        ReflectionTestUtils.setField(meter, "dailyRequests", 10);
        ReflectionTestUtils.setField(meter, "dailyTokens", 10000);
        ReflectionTestUtils.setField(meter, "warnPercent", 70);
        ReflectionTestUtils.setField(meter, "enforceBudget", false);
        meter.resetToday();
    }

    @Test
    @DisplayName("空状态：0 次、占比 0、未告警未超限")
    void empty() {
        AiUsageMeter.UsageSnapshot s = meter.getTodaySnapshot();
        assertEquals(0, s.totalRequests);
        assertEquals(0, s.usagePercent);
        assertFalse(s.warning);
        assertFalse(s.exceeded);
        assertEquals("application-side-estimate", s.source);
    }

    @Test
    @DisplayName("record 累计次数与各维度分类")
    void accumulate() {
        meter.recordChat("model-a", "你好世界", true);
        meter.recordVision("model-v", "一朵花", true);
        meter.recordChat("model-a", "失败啦", false);
        AiUsageMeter.UsageSnapshot s = meter.getTodaySnapshot();
        assertEquals(3, s.totalRequests);
        assertEquals(1, s.failures);
        assertEquals(2, s.byType.get("CHAT"));
        assertEquals(1, s.byType.get("VISION"));
        assertTrue(s.estimatedTokens > 0);
    }

    @Test
    @DisplayName("达到 70% 预算时告警，超预算时 exceeded；默认不强制")
    void warnAndExceed() {
        for (int i = 0; i < 7; i++) {
            meter.recordChat("m", "x", true);
        }
        assertTrue(meter.isWarning());
        AiUsageMeter.UsageSnapshot s = meter.getTodaySnapshot();
        assertEquals(70, s.usagePercent);
        assertTrue(s.warning);
        assertFalse(s.exceeded);
        assertTrue(meter.isAllowed(), "默认只提醒不强制");

        for (int i = 0; i < 4; i++) {
            meter.recordChat("m", "x", true);
        }
        s = meter.getTodaySnapshot();
        assertEquals(11, s.totalRequests);
        assertTrue(s.exceeded);
    }

    @Test
    @DisplayName("开启强制后超预算拒绝调用")
    void enforce() {
        ReflectionTestUtils.setField(meter, "enforceBudget", true);
        for (int i = 0; i < 10; i++) {
            meter.recordChat("m", "x", true);
        }
        assertFalse(meter.isAllowed());
    }

    @Test
    @DisplayName("resetToday 清零今日统计")
    void reset() {
        meter.recordChat("m", "x", true);
        assertEquals(1, meter.getTodaySnapshot().totalRequests);
        meter.resetToday();
        assertEquals(0, meter.getTodaySnapshot().totalRequests);
    }

    @Test
    @DisplayName("开启强制后 ensureAllowed 超限抛 429")
    void ensureAllowedThrows() {
        ReflectionTestUtils.setField(meter, "enforceBudget", true);
        meter.ensureAllowed();
        for (int i = 0; i < 10; i++) {
            meter.recordChat("m", "x", true);
        }
        AiCallException ex = assertThrows(AiCallException.class, meter::ensureAllowed);
        assertEquals(429, ex.getCode());
    }

    @Test
    @DisplayName("estimateTokens 中英文混合估算为正数")
    void estimate() {
        assertTrue(AiUsageMeter.estimateTokens("") >= 1);
        assertTrue(AiUsageMeter.estimateTokens("你好世界") > 0);
        assertTrue(AiUsageMeter.estimateTokens("hello world") > 0);
    }
}
