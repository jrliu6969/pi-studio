package com.jrl.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/** 通用拍照识别响应：领域/分支元信息 + 结构化字段 + 模型原始输出。 */
@Schema(description = "拍照识别响应")
public class RecognitionResponse {

    @Schema(description = "识别领域 key：flower / animal / object")
    private String domain;

    @Schema(description = "识别领域中文名")
    private String domainLabel;

    @Schema(description = "细化分支 key")
    private String branch;

    @Schema(description = "细化分支中文名")
    private String branchLabel;

    @Schema(description = "使用的视觉模型")
    private String model;

    @Schema(description = "模型原始输出文本")
    private String answer;

    @Schema(description = "解析后的结构化字段；模型未返回合法 JSON 时为空")
    private Map<String, Object> data;

    @Schema(description = "是否命中缓存")
    private boolean cached;

    @Schema(description = "链路追踪 ID")
    private String traceId;

    @Schema(description = "耗时（毫秒）")
    private long elapsedMs;

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }

    public String getDomainLabel() {
        return domainLabel;
    }

    public void setDomainLabel(String domainLabel) {
        this.domainLabel = domainLabel;
    }

    public String getBranch() {
        return branch;
    }

    public void setBranch(String branch) {
        this.branch = branch;
    }

    public String getBranchLabel() {
        return branchLabel;
    }

    public void setBranchLabel(String branchLabel) {
        this.branchLabel = branchLabel;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public Map<String, Object> getData() {
        return data;
    }

    public void setData(Map<String, Object> data) {
        this.data = data;
    }

    public boolean isCached() {
        return cached;
    }

    public void setCached(boolean cached) {
        this.cached = cached;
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
