package com.jrl.conversation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 统一问答请求：sessionId 为空时自动创建新会话；mode=basic|advanced|rag2|deep。 */
@Schema(description = "统一问答请求")
public class ChatRequest {

    @Schema(description = "会话 ID；不传则自动创建新会话")
    private String sessionId;

    @Schema(description = "用户问题", requiredMode = Schema.RequiredMode.REQUIRED)
    private String question;

    @Schema(description = "知识库/机构标识（可选）")
    private String organId;

    @Schema(description = "问答模式：basic 直接回答 / advanced 查资料回答 / rag2 仔细查资料 / deep 深度思考", defaultValue = "advanced")
    private String mode = "advanced";
    /** 可选：限定在哪些资料分类中检索；为空表示全部资料。 */
    @Schema(description = "只在这些资料分类中检索（可多选；不传表示全部资料）")
    private List<String> categories;

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getOrganId() {
        return organId;
    }

    public void setOrganId(String organId) {
        this.organId = organId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories;
    }
}
