package com.jrl.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TraceContextTest {

    @AfterEach
    void cleanUp() {
        TraceContext.clear();
    }

    @Test
    @DisplayName("generate 产生 16 位十六进制且互不相同")
    void generate() {
        String a = TraceContext.generate();
        String b = TraceContext.generate();
        assertEquals(16, a.length());
        assertTrue(a.matches("[0-9a-f]{16}"));
        assertNotEquals(a, b);
    }

    @Test
    @DisplayName("set/current/clear 正常读写清理 MDC")
    void setCurrentClear() {
        assertNull(TraceContext.current());
        TraceContext.set("abc123");
        assertEquals("abc123", TraceContext.current());
        TraceContext.clear();
        assertNull(TraceContext.current());
    }

    @Test
    @DisplayName("capture/restore 跨线程传递 traceId")
    void captureRestore() throws Exception {
        TraceContext.set("trace-thread-1");
        Map<String, String> snapshot = TraceContext.capture();

        final String[] seen = new String[1];
        Thread worker = new Thread(() -> {
            TraceContext.restore(snapshot);
            seen[0] = TraceContext.current();
            TraceContext.clear();
        });
        worker.start();
        worker.join();

        assertEquals("trace-thread-1", seen[0]);
        assertEquals("trace-thread-1", TraceContext.current());
    }

    @Test
    @DisplayName("fromHeader 拒绝空值与超长值")
    void fromHeader() {
        assertNull(TraceContext.fromHeader(null));
        assertNull(TraceContext.fromHeader("   "));
        assertEquals("abc", TraceContext.fromHeader("  abc  "));
        assertNull(TraceContext.fromHeader("x".repeat(65)));
    }
}
