package com.jrl.eval;

import io.swagger.v3.oas.annotations.media.Schema;

/** 评测题目：问题 + 期望命中的关键词（可选）。 */
@Schema(description = "评测题目")
public class EvalCase {

    @Schema(description = "题目 ID")
    private String id;

    @Schema(description = "问题", requiredMode = Schema.RequiredMode.REQUIRED)
    private String question;

    @Schema(description = "期望参考资料中包含的关键词；不填则只评估回答相关性与忠实度")
    private String expectKeyword;

    public EvalCase() {}

    public EvalCase(String id, String question, String expectKeyword) {
        this.id = id;
        this.question = question;
        this.expectKeyword = expectKeyword;
    }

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
}
