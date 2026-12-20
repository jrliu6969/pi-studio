package com.jrl.conversation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 会话中的单条消息（用户或助手）。 */
public class ChatMessage {

    private String id;
    private String role;
    private String content;
    private String mode;
    private List<Map<String, Object>> references = new ArrayList<>();
    /** 深度思考步骤（仅 deep 模式助手消息有值），用于刷新会话后仍能回看思考过程。 */
    private List<Map<String, Object>> steps = new ArrayList<>();

    private String traceId;
    private long createdAt;

    public ChatMessage() {}

    public ChatMessage(
            String id,
            String role,
            String content,
            String mode,
            List<Map<String, Object>> references,
            String traceId,
            long createdAt) {
        this.id = id;
        this.role = role;
        this.content = content;
        this.mode = mode;
        this.references = references == null ? new ArrayList<>() : references;
        this.traceId = traceId;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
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

    public List<Map<String, Object>> getSteps() {
        return steps;
    }

    public void setSteps(List<Map<String, Object>> steps) {
        this.steps = steps == null ? new ArrayList<>() : steps;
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
