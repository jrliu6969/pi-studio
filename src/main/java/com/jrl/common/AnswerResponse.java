package com.jrl.common;

import java.util.List;
import java.util.Map;

/**
 * 统一的问答响应：答案与引用分离，流式与非流式共用同一套语义。
 */
public class AnswerResponse {

    private String answer;
    private List<Map<String, Object>> references;
    private long timestamp;

    public AnswerResponse() {
        this.timestamp = System.currentTimeMillis();
    }

    public AnswerResponse(String answer, List<Map<String, Object>> references) {
        this.answer = answer;
        this.references = references;
        this.timestamp = System.currentTimeMillis();
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public List<Map<String, Object>> getReferences() {
        return references;
    }

    public void setReferences(List<Map<String, Object>> references) {
        this.references = references;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
}
