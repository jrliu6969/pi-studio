package com.jrl.common;

import java.util.List;
import java.util.Map;

public class StreamResponse {
    private String text; // 模型生成的回答（文字片段）
    private List<Map<String, Object>> references; // 引用的文档元数据（通常只在流的第一块发送）
    private boolean isFinal; // 是否是最后一块

    public StreamResponse(String text) {
        this.text = text;
    }

    public StreamResponse(List<Map<String, Object>> references) {
        this.references = references;
    }

    // Getters and Setters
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

    public boolean isFinal() {
        return isFinal;
    }

    public void setFinal(boolean isFinal) {
        this.isFinal = isFinal;
    }
}
