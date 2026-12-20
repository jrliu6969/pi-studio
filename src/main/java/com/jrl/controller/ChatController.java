package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.conversation.ChatAnswer;
import com.jrl.conversation.ChatRequest;
import com.jrl.conversation.ChatStreamEvent;
import com.jrl.service.ChatService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

/**
 * 统一问答入口：服务端维护会话历史，一个接口覆盖 基础 / 高级 / RAG2 三种模式。
 * 前端工作台使用本组接口；原有 /rag/* 接口保持兼容。
 */
@RestController
@RequestMapping("/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/ask")
    @RateLimit(key = "chat-ask", timeWindow = 60, maxRequests = 30)
    public Result<ChatAnswer> ask(@RequestBody ChatRequest request) {
        return Result.success(chatService.ask(request));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(key = "chat-stream", timeWindow = 60, maxRequests = 15)
    public Flux<ChatStreamEvent> stream(@RequestBody ChatRequest request) {
        return chatService.stream(request);
    }
}
