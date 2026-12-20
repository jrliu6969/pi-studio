package com.jrl.common;

import java.util.List;
import java.util.Map;

/**
 * RAG 2.0 响应：答案 + 增强引用 + 每路召回轨迹 + 阶段耗时。
 */
public class Rag2Response {

    private String answer;
    /** 增强引用：filename/page/content/relevance/source/parentId。 */
    private List<Map<String, Object>> references;
    /** 各路召回明细：{source:"vector|bm25|both", query, chunks:[{content,relevance,...}]}。 */
    private List<Map<String, Object>> retrievalTraces;
    /** 阶段耗时：{stage, ms}。 */
    private List<Map<String, Object>> stages;
    /** 是否使用父子切片、是否启用 Query 改写。 */
    private boolean parentChildEnabled;
    private boolean queryRewriteEnabled;
    /** 改写后的问题列表。 */
    private List<String> queries;
    private long elapsedMs;
    private String traceId;

    public Rag2Response() {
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

    public List<Map<String, Object>> getRetrievalTraces() {
        return retrievalTraces;
    }

    public void setRetrievalTraces(List<Map<String, Object>> retrievalTraces) {
        this.retrievalTraces = retrievalTraces;
    }

    public List<Map<String, Object>> getStages() {
        return stages;
    }

    public void setStages(List<Map<String, Object>> stages) {
        this.stages = stages;
    }

    public boolean isParentChildEnabled() {
        return parentChildEnabled;
    }

    public void setParentChildEnabled(boolean parentChildEnabled) {
        this.parentChildEnabled = parentChildEnabled;
    }

    public boolean isQueryRewriteEnabled() {
        return queryRewriteEnabled;
    }

    public void setQueryRewriteEnabled(boolean queryRewriteEnabled) {
        this.queryRewriteEnabled = queryRewriteEnabled;
    }

    public List<String> getQueries() {
        return queries;
    }

    public void setQueries(List<String> queries) {
        this.queries = queries;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }
}
