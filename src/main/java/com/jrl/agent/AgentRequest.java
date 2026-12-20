package com.jrl.agent;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/** Agent 对话请求体。 */
@Schema(description = "AI Agent 对话请求")
public class AgentRequest {

    @Schema(description = "用户问题", requiredMode = Schema.RequiredMode.REQUIRED)
    private String question;

    @Schema(description = "历史对话数组，元素格式：{\"role\":\"user|assistant\",\"content\":\"...\"}")
    private List<Map<String, String>> history;
    /** 可选：服务端会话 id。传入后自动读写 Agent 记忆，前端无需再维护 history。 */
    @Schema(description = "服务端会话 ID；传入后自动读写 Agent 会话记忆")
    private String sessionId;

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public List<Map<String, String>> getHistory() {
        return history;
    }

    public void setHistory(List<Map<String, String>> history) {
        this.history = history;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }
}
