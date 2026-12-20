package com.jrl.common;

import java.util.List;
import java.util.Map;

/**
 * M1 识花 × 知识库联动响应：花名 + 组合答案 + 引用 + 分阶段耗时。
 */
public class FlowerRagResponse {

    private String flowerName;          // 识花得到的花名
    private String combinedAnswer;      // 组合答案（"这是什么 + 怎么养 + 有无毒性"）
    private String knowMoreAnswer;      // 知识库原始答案
    private List<Map<String, Object>> references;
    private long recognizeMs;           // 识花阶段耗时
    private long ragMs;                 // 知识库阶段耗时
    private long totalMs;
    private boolean knowledgeHit;       // 知识库是否命中
    private String traceId;

    public FlowerRagResponse() {
    }

    public String getFlowerName() {
        return flowerName;
    }

    public void setFlowerName(String flowerName) {
        this.flowerName = flowerName;
    }

    public String getCombinedAnswer() {
        return combinedAnswer;
    }

    public void setCombinedAnswer(String combinedAnswer) {
        this.combinedAnswer = combinedAnswer;
    }

    public String getKnowMoreAnswer() {
        return knowMoreAnswer;
    }

    public void setKnowMoreAnswer(String knowMoreAnswer) {
        this.knowMoreAnswer = knowMoreAnswer;
    }

    public List<Map<String, Object>> getReferences() {
        return references;
    }

    public void setReferences(List<Map<String, Object>> references) {
        this.references = references;
    }

    public long getRecognizeMs() {
        return recognizeMs;
    }

    public void setRecognizeMs(long recognizeMs) {
        this.recognizeMs = recognizeMs;
    }

    public long getRagMs() {
        return ragMs;
    }

    public void setRagMs(long ragMs) {
        this.ragMs = ragMs;
    }

    public long getTotalMs() {
        return totalMs;
    }

    public void setTotalMs(long totalMs) {
        this.totalMs = totalMs;
    }

    public boolean isKnowledgeHit() {
        return knowledgeHit;
    }

    public void setKnowledgeHit(boolean knowledgeHit) {
        this.knowledgeHit = knowledgeHit;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }
}
