package com.jrl.service;

import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.observability.AiUsageMeter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 纯模型直接回答：不访问向量库/知识库，Qdrant 离线也能正常对话。
 * 用于工作台的「直接回答」模式；携带最近多轮历史。
 */
@Service
public class DirectChatService {

    private static final String SYSTEM = """
            你是一个友好、可靠的中文助手。请直接、准确地回答用户问题；
            不确定或不知道时明确说明，不要编造。回答简洁自然，不要使用“作为AI”之类的套话。
            """;
    private static final int MAX_HISTORY_MESSAGES = 16;

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;

    @Autowired(required = false)
    private AiUsageMeter usageMeter;

    public DirectChatService(ChatClient.Builder builder, ModelOptionsFactory optionsFactory) {
        this.chatClient = builder.build();
        this.optionsFactory = optionsFactory;
    }

    public String chat(String question, List<Map<String, String>> history) {
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        List<Message> messages = buildMessages(question, history);
        try {
            String answer = chatClient
                    .prompt()
                    .system(SYSTEM)
                    .messages(messages)
                    .options(optionsFactory.chatOptions(null, 0.7).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat("direct", question, true);
            }
            return answer == null ? "" : answer.trim();
        } catch (RuntimeException e) {
            if (usageMeter != null) {
                usageMeter.recordChat("direct", question, false);
            }
            throw e;
        }
    }

    /** 真流式输出：逐段返回模型生成的文本增量。 */
    public Flux<String> stream(String question, List<Map<String, String>> history) {
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        List<Message> messages = buildMessages(question, history);
        AtomicBoolean recorded = new AtomicBoolean(false);
        return chatClient
                .prompt()
                .system(SYSTEM)
                .messages(messages)
                .options(optionsFactory.chatOptions(null, 0.7).mutate())
                .stream()
                .content()
                .filter(chunk -> chunk != null && !chunk.isEmpty())
                .doOnComplete(() -> recordUsage(question, true, recorded))
                .doOnError(e -> recordUsage(question, false, recorded))
                .doOnCancel(() -> recordUsage(question, false, recorded));
    }

    private List<Message> buildMessages(String question, List<Map<String, String>> history) {
        List<Message> messages = new ArrayList<>();
        if (history != null && !history.isEmpty()) {
            int from = Math.max(0, history.size() - MAX_HISTORY_MESSAGES);
            for (int i = from; i < history.size(); i++) {
                Map<String, String> turn = history.get(i);
                if (turn == null) {
                    continue;
                }
                String content = turn.get("content");
                if (content == null || content.isBlank()) {
                    continue;
                }
                if ("user".equalsIgnoreCase(turn.get("role"))) {
                    messages.add(new UserMessage(content));
                } else if ("assistant".equalsIgnoreCase(turn.get("role"))) {
                    messages.add(new AssistantMessage(content));
                }
            }
        }
        messages.add(new UserMessage(question));
        return messages;
    }

    private void recordUsage(String question, boolean success, AtomicBoolean recorded) {
        if (usageMeter != null && recorded.compareAndSet(false, true)) {
            usageMeter.recordChat("direct", question, success);
        }
    }
}
