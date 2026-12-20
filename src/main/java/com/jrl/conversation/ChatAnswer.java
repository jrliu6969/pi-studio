package com.jrl.conversation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 统一问答响应：答案 + 引用 + 会话定位信息。 */
@Schema(description = "统一问答响应")
public class ChatAnswer {

    @Schema(description = "会话 ID")
    private String sessionId;

    @Schema(description = "本次助手回答的消息 ID")
    private String messageId;

    @Schema(description = "会话标题")
    private String title;

    @Schema(description = "模型回答")
    private String answer;

    @Schema(description = "使用的问答模式")
    private String mode;

    @Schema(description = "检索到的参考资料列表")
    private List<Map<String, Object>> references = new ArrayList<>();

    @Schema(description = "链路追踪 ID")
    private String traceId;

    @Schema(description = "本次问答耗时（毫秒）")
    private long elapsedMs;

    public ChatAnswer() {}

    public ChatAnswer(
            String sessionId,
            String messageId,
            String title,
            String answer,
            String mode,
            List<Map<String, Object>> references,
            String traceId,
            long elapsedMs) {
        this.sessionId = sessionId;
        this.messageId = messageId;
        this.title = title;
        this.answer = answer;
        this.mode = mode;
        this.references = references == null ? new ArrayList<>() : references;
        this.traceId = traceId;
        this.elapsedMs = elapsedMs;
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

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public List<Map<String, Object>> getReferences() {
        return references;
    }

    public void setReferences(List<Map<String, Object>> references) {
        this.references = references == null ? new ArrayList<>() : references;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }
}
