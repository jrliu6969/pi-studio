package com.jrl.eval;

/** 单题评测结果。 */
public class EvalCaseResult {

    private String id;
    private String question;
    private String expectKeyword;
    private String answer;
    private int referenceCount;
    private Boolean retrievalHit;
    private Double citationCoverage;
    private Double answerRelevance;
    private Double faithfulnessProxy;
    private long latencyMs;
    private String error;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getExpectKeyword() {
        return expectKeyword;
    }

    public void setExpectKeyword(String expectKeyword) {
        this.expectKeyword = expectKeyword;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public int getReferenceCount() {
        return referenceCount;
    }

    public void setReferenceCount(int referenceCount) {
        this.referenceCount = referenceCount;
    }

    public Boolean getRetrievalHit() {
        return retrievalHit;
    }

    public void setRetrievalHit(Boolean retrievalHit) {
        this.retrievalHit = retrievalHit;
    }

    public Double getCitationCoverage() {
        return citationCoverage;
    }

    public void setCitationCoverage(Double citationCoverage) {
        this.citationCoverage = citationCoverage;
    }

    public Double getAnswerRelevance() {
        return answerRelevance;
    }

    public void setAnswerRelevance(Double answerRelevance) {
        this.answerRelevance = answerRelevance;
    }

    public Double getFaithfulnessProxy() {
        return faithfulnessProxy;
    }

    public void setFaithfulnessProxy(Double faithfulnessProxy) {
        this.faithfulnessProxy = faithfulnessProxy;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }
}
