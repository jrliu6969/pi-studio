package com.jrl.service;

import com.jrl.conversation.ChatAnswer;
import com.jrl.conversation.ChatRequest;
import com.jrl.conversation.ChatStreamEvent;
import reactor.core.publisher.Flux;

/** 统一问答服务：会话历史自动维护，按模式路由到基础/高级/RAG2 链路。 */
public interface ChatService {

    ChatAnswer ask(ChatRequest request);

    Flux<ChatStreamEvent> stream(ChatRequest request);
}
