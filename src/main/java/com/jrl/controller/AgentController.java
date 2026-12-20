package com.jrl.controller;

import com.jrl.agent.AgentRequest;
import com.jrl.agent.AgentResponse;
import com.jrl.agent.AgentService;
import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.common.StreamResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * AI Agent 接口：模型自主调用工具完成请求，并返回工具调用轨迹供前端解释。
 */
@RestController
@RequestMapping("/agent")
public class AgentController {

    private static final Logger logger = LoggerFactory.getLogger(AgentController.class);

    private final AgentService agentService;
    private final com.jrl.agent.AgentMemory agentMemory;

    /** 测试兼容构造：不启用会话记忆。 */
    public AgentController(AgentService agentService) {
        this(agentService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AgentController(AgentService agentService, com.jrl.agent.AgentMemory agentMemory) {
        this.agentService = agentService;
        this.agentMemory = agentMemory;
    }

    /** 非流式对话：答案 + 工具调用轨迹。 */
    @PostMapping("/chat")
    @RateLimit(key = "agent-chat", timeWindow = 60, maxRequests = 15)
    public Result<AgentResponse> chat(@RequestBody AgentRequest request) {
        String question = request == null ? null : request.getQuestion();
        if (question == null || question.isBlank()) {
            return Result.badRequest("问题不能为空");
        }
        String sessionId = request.getSessionId();
        List<Map<String, String>> history = resolveHistory(request, sessionId);
        logger.info("Agent对话 - 问题: {}, 历史轮数: {}, 会话: {}", question, history.size() / 2, sessionId);
        AgentResponse response = agentService.chat(question, history);
        if (agentMemory != null && sessionId != null && !sessionId.isBlank()) {
            agentMemory.append(sessionId, question, response.answer());
        }
        return Result.success(response);
    }

    /** 流式对话（SSE）：逐字输出，前端打字机效果。 */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(key = "agent-stream", timeWindow = 60, maxRequests = 10)
    public Flux<StreamResponse> chatStream(@RequestBody AgentRequest request) {
        String question = request == null ? null : request.getQuestion();
        if (question == null || question.isBlank()) {
            return Flux.just(new StreamResponse("问题不能为空"));
        }
        List<Map<String, String>> history = request.getHistory() == null
                ? new ArrayList<>() : request.getHistory();
        return agentService.chatStream(question, history).map(StreamResponse::new);
    }

    /** 会话列表：服务端记忆的所有 sessionId 与轮数。 */
    @GetMapping("/sessions")
    public Result<Map<String, Object>> sessions() {
        if (agentMemory == null) {
            return Result.success(Map.of("sessions", List.of(), "count", 0));
        }
        List<Map<String, Object>> sessions = agentMemory.list();
        return Result.success(Map.of("sessions", sessions, "count", sessions.size()));
    }

    /** 清空某个会话的记忆。 */
    @DeleteMapping("/sessions")
    public Result<String> clearSession(@RequestParam String sessionId) {
        if (agentMemory != null) {
            agentMemory.clear(sessionId);
        }
        return Result.success("会话已清空");
    }

    /** 读取某个会话的历史。 */
    @GetMapping("/sessions/history")
    public Result<Map<String, Object>> sessionHistory(@RequestParam String sessionId) {
        if (agentMemory == null) {
            return Result.success(Map.of("messages", List.of()));
        }
        return Result.success(Map.of("messages", agentMemory.load(sessionId)));
    }

    /** Agent 能力与开关状态。 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(Map.of("enabled", agentService.isEnabled()));
    }

    /** 有 sessionId 时优先读服务端记忆；否则沿用请求体 history（向后兼容）。 */
    private List<Map<String, String>> resolveHistory(AgentRequest request, String sessionId) {
        if (sessionId != null && !sessionId.isBlank() && agentMemory != null) {
            return agentMemory.load(sessionId);
        }
        return request.getHistory() == null ? new ArrayList<>() : request.getHistory();
    }
}
