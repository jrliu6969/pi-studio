package com.jrl.common;

import java.util.List;
import java.util.Map;

/**
 * 多模态统一响应：答案 + 阶段轨迹 + 元信息，供前端逐段展示后端处理过程。
 */
public class MultimodalResponse {

    private String answer;
    private String scene;
    private String sceneLabel;
    private String systemPrompt;
    private int imageCount;
    private long elapsedMs;
    private String model;
    private String traceId;
    private List<Map<String, Object>> references;

    /** 阶段耗时轨迹，例如 [{stage:"识花", ms:820}, {stage:"知识库检索", ms:640}]。 */
    private List<Map<String, Object>> stages;

    public MultimodalResponse() {
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public String getScene() {
        return scene;
    }

    public void setScene(String scene) {
        this.scene = scene;
    }

    public String getSceneLabel() {
        return sceneLabel;
    }

    public void setSceneLabel(String sceneLabel) {
        this.sceneLabel = sceneLabel;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public int getImageCount() {
        return imageCount;
    }

    public void setImageCount(int imageCount) {
        this.imageCount = imageCount;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public List<Map<String, Object>> getReferences() {
        return references;
    }

    public void setReferences(List<Map<String, Object>> references) {
        this.references = references;
    }

    public List<Map<String, Object>> getStages() {
        return stages;
    }

    public void setStages(List<Map<String, Object>> stages) {
        this.stages = stages;
    }
}
