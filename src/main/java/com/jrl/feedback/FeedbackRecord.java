package com.jrl.feedback;

import io.swagger.v3.oas.annotations.media.Schema;

/** 用户对一条回答的反馈：rating 为 up / down，可附原因与上下文。 */
@Schema(description = "回答反馈")
public class FeedbackRecord {

    @Schema(description = "反馈 ID（提交后自动生成）")
    private String id;

    @Schema(description = "所属会话 ID")
    private String sessionId;

    @Schema(description = "被评价的助手消息 ID")
    private String messageId;

    @Schema(description = "对应的用户问题")
    private String question;

    @Schema(description = "被评价的回答内容")
    private String answer;

    @Schema(
            description = "反馈类型：up 有用 / down 不太准",
            allowableValues = {"up", "down"},
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String rating;

    @Schema(description = "反馈原因（可选）")
    private String reason;

    @Schema(description = "回答使用的问答模式")
    private String mode;

    @Schema(description = "知识库/机构标识")
    private String organId;

    @Schema(description = "链路追踪 ID")
    private String traceId;

    @Schema(description = "提交时间戳（毫秒）")
    private long createdAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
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

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public String getRating() {
        return rating;
    }

    public void setRating(String rating) {
        this.rating = rating;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getOrganId() {
        return organId;
    }

    public void setOrganId(String organId) {
        this.organId = organId;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
