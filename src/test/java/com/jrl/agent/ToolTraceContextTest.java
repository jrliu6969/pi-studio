package com.jrl.agent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ToolTraceContext 纯单元测试：轨迹采集、隔离与截断。 */
class ToolTraceContextTest {

    private final ToolTraceContext ctx = new ToolTraceContext();

    @AfterEach
    void clean() {
        ctx.end(); // 确保清理
    }

    @Test
    @DisplayName("未 begin 时 record 静默忽略，end 返回空")
    void withoutBegin() {
        ctx.record("t", "a", "r", 1);
        assertTrue(ctx.end().isEmpty());
    }

    @Test
    @DisplayName("begin 后记录多条，end 按序返回并清理")
    void recordAndEnd() {
        ctx.begin();
        ctx.record("tool1", "arg1", "res1", 10);
        ctx.record("tool2", "arg2", "res2", 20);
        List<ToolTrace> traces = ctx.end();
        assertEquals(2, traces.size());
        assertEquals("tool1", traces.get(0).tool());
        assertEquals("arg1", traces.get(0).arguments());
        assertEquals("res2", traces.get(1).result());
        assertEquals(20, traces.get(1).costMs());
        // end 后应已清理
        assertTrue(ctx.end().isEmpty());
    }

    @Test
    @DisplayName("超长文本被截断")
    void abbreviate() {
        ctx.begin();
        String longText = "x".repeat(3000);
        ctx.record("t", longText, longText, 5);
        ToolTrace trace = ctx.end().get(0);
        assertTrue(trace.arguments().length() < 600);
        assertTrue(trace.result().length() < 1300);
        assertTrue(trace.result().contains("已截断"));
    }

    @Test
    @DisplayName("null 参数转为空串，不抛异常")
    void nullSafe() {
        ctx.begin();
        ctx.record("t", null, null, 1);
        ToolTrace trace = ctx.end().get(0);
        assertEquals("", trace.arguments());
        assertEquals("", trace.result());
    }

    @Test
    @DisplayName("两次 begin 之间轨迹隔离")
    void isolation() {
        ctx.begin();
        ctx.record("first", "", "", 1);
        ctx.end();
        ctx.begin();
        assertTrue(ctx.end().isEmpty(), "新的 begin 不应包含上一次的轨迹");
    }
}
