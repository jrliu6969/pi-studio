package com.jrl.common;

import org.slf4j.MDC;

import java.util.Map;
import java.util.UUID;

/**
 * 链路追踪上下文：基于 SLF4J MDC 在线程内保存 traceId。
 * 过滤器负责生成/透传与清理；异步线程需用 capture()/restore() 显式传递。
 */
public final class TraceContext {

    public static final String TRACE_ID = "traceId";
    public static final String HEADER = "X-Trace-Id";
    private static final int MAX_LENGTH = 64;

    private TraceContext() {
    }

    /** 当前线程的 traceId，未设置时返回 null。 */
    public static String current() {
        return MDC.get(TRACE_ID);
    }

    /** 生成一个新的短 traceId（16 位十六进制）。 */
    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public static void set(String traceId) {
        MDC.put(TRACE_ID, traceId);
    }

    public static void clear() {
        MDC.remove(TRACE_ID);
    }

    /** 取当前 MDC 快照，供异步线程传递。 */
    public static Map<String, String> capture() {
        return MDC.getCopyOfContextMap();
    }

    /** 在异步线程中恢复 MDC 快照；传 null 时清空，避免上一个任务残留。 */
    public static void restore(Map<String, String> context) {
        if (context == null || context.isEmpty()) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }

    /** 从请求头取值；缺失或异常超长时返回 null，调用方据此生成新值。 */
    public static String fromHeader(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        String trimmed = headerValue.trim();
        return trimmed.length() <= MAX_LENGTH ? trimmed : null;
    }
}
