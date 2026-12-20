package com.jrl.eval;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 运行评测的请求：可传入自定义题目，不传则使用内置评测集。 */
@Schema(description = "运行评测请求")
public class EvalRequest {

    @Schema(description = "知识库/机构标识（可选）")
    private String organId;

    @Schema(description = "只在这些资料分类中检索（可多选；不传表示全部资料）")
    private List<String> categories;

    @Schema(description = "问答模式：rag2 仔细查资料（默认）/ advanced 查资料回答", defaultValue = "rag2")
    private String mode = "rag2";

    @Schema(description = "最多评测多少题（默认 3，最大 20；每题会调用一次模型，注意额度）")
    private Integer limit = 3;

    @Schema(description = "自定义评测题目；不传则使用内置评测集")
    private List<EvalCase> cases;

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
        this.categories = categories;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Integer getLimit() {
        return limit;
    }

    public void setLimit(Integer limit) {
        this.limit = limit;
    }

    public List<EvalCase> getCases() {
        return cases;
    }

    public void setCases(List<EvalCase> cases) {
        this.cases = cases;
    }
}
