package com.jrl.config.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.LayoutBase;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 结构化日志 Layout：把每个日志事件序列化为一行 JSON，便于采集与检索。
 *
 * <p>用项目已有的 Jackson 实现，不引入 logstash-logback-encoder 等第三方依赖，
 * 保持离线可构建；字段固定包含时间/级别/线程/类名/traceId/消息/异常摘要。
 */
public class JsonLogLayout extends LayoutBase<ILoggingEvent> {

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public String doLayout(ILoggingEvent event) {
        Map<String, Object> log = new LinkedHashMap<>();
        log.put("@timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
        log.put("level", event.getLevel().levelStr);
        log.put("thread", event.getThreadName());
        log.put("logger", event.getLoggerName());
        Object traceId = event.getMDCPropertyMap().get("traceId");
        if (traceId != null) {
            log.put("traceId", traceId);
        }
        log.put("message", event.getFormattedMessage());
        IThrowableProxy error = event.getThrowableProxy();
        if (error != null) {
            Map<String, Object> exception = new LinkedHashMap<>();
            exception.put("class", error.getClassName());
            exception.put("message", error.getMessage());
            log.put("exception", exception);
        }
        try {
            return mapper.writeValueAsString(log) + System.lineSeparator();
        } catch (Exception e) {
            // 序列化失败时退化为纯文本，绝不因日志组件影响业务
            return event.getFormattedMessage() + System.lineSeparator();
        }
    }

    @Override
    public String getContentType() {
        return "application/json";
    }
}
