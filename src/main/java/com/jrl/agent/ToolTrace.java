package com.jrl.agent;

/**
 * 一次工具调用的轨迹记录，用于向前端解释"模型为什么这么答"。
 *
 * @param tool      工具名
 * @param arguments 模型传入的入参（JSON 字符串）
 * @param result    工具返回结果（已做长度截断）
 * @param costMs    耗时毫秒
 */
public record ToolTrace(String tool, String arguments, String result, long costMs) {
}
