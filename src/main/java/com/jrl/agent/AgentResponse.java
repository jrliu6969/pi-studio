package com.jrl.agent;

import java.util.List;

/**
 * Agent 对话响应：答案 + 工具调用轨迹（可解释性）。
 *
 * @param answer    最终回答
 * @param toolCalls 本次回答过程中模型自主调用的工具轨迹（可能为空）
 * @param timestamp 时间戳
 */
public record AgentResponse(String answer, List<ToolTrace> toolCalls, long timestamp) {

    public AgentResponse(String answer, List<ToolTrace> toolCalls) {
        this(answer, toolCalls == null ? List.of() : toolCalls, System.currentTimeMillis());
    }
}
