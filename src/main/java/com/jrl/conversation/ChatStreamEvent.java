package com.jrl.conversation;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/** 统一流式问答事件：meta / references / delta / done / error。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatStreamEvent {

    private String type;
    private String sessionId;
    private String messageId;
    private String mode;
    private String title;
    private String traceId;
    private String text;
    private List<Map<String, Object>> references;
    private Long elapsedMs;
    private String error;
    /** 深度思考步骤事件字段：步骤 key / 标题（复用 title）/ 状态（running|done）/ 补充说明。 */
    private String step;

    private String status;
    private String detail;

    public ChatStreamEvent() {}

    public static ChatStreamEvent meta(String sessionId, String messageId, String mode, String traceId, String title) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "meta";
        e.sessionId = sessionId;
        e.messageId = messageId;
        e.mode = mode;
        e.traceId = traceId;
        e.title = title;
        return e;
    }

    public static ChatStreamEvent references(String sessionId, List<Map<String, Object>> references) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "references";
        e.sessionId = sessionId;
        e.references = references;
        return e;
    }

    public static ChatStreamEvent delta(String sessionId, String text) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "delta";
        e.sessionId = sessionId;
        e.text = text;
        return e;
    }

    public static ChatStreamEvent done(
            String sessionId, String messageId, String mode, String traceId, long elapsedMs, String title) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "done";
        e.sessionId = sessionId;
        e.messageId = messageId;
        e.mode = mode;
        e.traceId = traceId;
        e.elapsedMs = elapsedMs;
        e.title = title;
        return e;
    }

    public static ChatStreamEvent error(String sessionId, String error) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "error";
        e.sessionId = sessionId;
        e.error = error;
        return e;
    }

    public static ChatStreamEvent step(String step, String title, String status, String detail) {
        ChatStreamEvent e = new ChatStreamEvent();
        e.type = "step";
        e.step = step;
        e.title = title;
        e.status = status;
        e.detail = detail;
        return e;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public List<Map<String, Object>> getReferences() {
        return references;
    }

    public void setReferences(List<Map<String, Object>> references) {
        this.references = references;
    }

    public Long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(Long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getStep() {
        return step;
    }

    public void setStep(String step) {
        this.step = step;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }
}
