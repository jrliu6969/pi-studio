package com.jrl.eval;

import java.util.ArrayList;
import java.util.List;

/** 一次评测的汇总报告。 */
public class EvalReport {

    private String id;
    private long createdAt;
    private String mode;
    private String organId;
    private List<String> categories = new ArrayList<>();
    private int total;
    private int succeeded;
    private double retrievalHitRate;
    private double avgAnswerRelevance;
    private double avgFaithfulness;
    private long avgLatencyMs;
    private List<EvalCaseResult> cases = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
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

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories == null ? new ArrayList<>() : categories;
    }

    public int getTotal() {
        return total;
    }

    public void setTotal(int total) {
        this.total = total;
    }

    public int getSucceeded() {
        return succeeded;
    }

    public void setSucceeded(int succeeded) {
        this.succeeded = succeeded;
    }

    public double getRetrievalHitRate() {
        return retrievalHitRate;
    }

    public void setRetrievalHitRate(double retrievalHitRate) {
        this.retrievalHitRate = retrievalHitRate;
    }

    public double getAvgAnswerRelevance() {
        return avgAnswerRelevance;
    }

    public void setAvgAnswerRelevance(double avgAnswerRelevance) {
        this.avgAnswerRelevance = avgAnswerRelevance;
    }

    public double getAvgFaithfulness() {
        return avgFaithfulness;
    }

    public void setAvgFaithfulness(double avgFaithfulness) {
        this.avgFaithfulness = avgFaithfulness;
    }

    public long getAvgLatencyMs() {
        return avgLatencyMs;
    }

    public void setAvgLatencyMs(long avgLatencyMs) {
        this.avgLatencyMs = avgLatencyMs;
    }

    public List<EvalCaseResult> getCases() {
        return cases;
    }

    public void setCases(List<EvalCaseResult> cases) {
        this.cases = cases == null ? new ArrayList<>() : cases;
    }
}
