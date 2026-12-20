package com.jrl.agent;

import com.jrl.common.AiCallException;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

/** Agent 对话服务：模型自主调用工具完成用户请求。 */
public interface AgentService {

    /** 非流式对话。history 元素为 {role:user|assistant, content:...}。 */
    AgentResponse chat(String question, List<Map<String, String>> history);

    /** 流式对话（SSE）。每个字符串片段是一段文本增量。 */
    Flux<String> chatStream(String question, List<Map<String, String>> history);

    /** Agent 是否启用。 */
    boolean isEnabled();
}
