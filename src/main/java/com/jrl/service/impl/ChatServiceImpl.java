package com.jrl.service.impl;

import com.jrl.common.AiCallException;
import com.jrl.common.AnswerResponse;
import com.jrl.common.Rag2Response;
import com.jrl.common.StreamResponse;
import com.jrl.common.TraceContext;
import com.jrl.conversation.ChatAnswer;
import com.jrl.conversation.ChatMessage;
import com.jrl.conversation.ChatRequest;
import com.jrl.conversation.ChatStreamEvent;
import com.jrl.conversation.Conversation;
import com.jrl.conversation.ConversationStore;
import com.jrl.deepthink.DeepThinkService;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.ChatService;
import com.jrl.service.DirectChatService;
import com.jrl.service.Rag2Service;
import com.jrl.util.AiErrorResolver;
import com.jrl.util.CategoryUtil;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 统一问答编排：维护服务端会话历史，按 mode 路由到既有三条问答链路，
 * 统一输出答案 + 引用 + 会话/消息定位信息；流式接口输出结构化事件。
 */
@Service
public class ChatServiceImpl implements ChatService {

    private static final Logger logger = LoggerFactory.getLogger(ChatServiceImpl.class);
    private static final int MAX_HISTORY_MESSAGES = 20;

    private final DirectChatService directChatService;
    private final AdvancedRagService advancedRagService;
    private final Rag2Service rag2Service;
    private final ConversationStore conversationStore;
    private final DeepThinkService deepThinkService;

    public ChatServiceImpl(
            DirectChatService directChatService,
            AdvancedRagService advancedRagService,
            Rag2Service rag2Service,
            ConversationStore conversationStore,
            DeepThinkService deepThinkService) {
        this.directChatService = directChatService;
        this.advancedRagService = advancedRagService;
        this.rag2Service = rag2Service;
        this.conversationStore = conversationStore;
        this.deepThinkService = deepThinkService;
    }

    @Override
    public ChatAnswer ask(ChatRequest request) {
        long start = System.currentTimeMillis();
        String question = requireQuestion(request);
        String mode = normalizeMode(request.getMode());
        String organId = request.getOrganId();
        List<String> categories = CategoryUtil.normalizeList(request.getCategories());

        Conversation initial = resolveConversation(request.getSessionId());
        List<Map<String, String>> history = toHistory(initial);
        Conversation conv = conversationStore.appendMessage(initial.getId(), userMessage(question, mode));

        AnswerResult result = "deep".equals(mode)
                ? runDeepSync(question, organId, categories, history)
                : answer(question, organId, history, mode, categories);
        String assistantId = newId();
        ChatMessage assistant = assistantMessage(assistantId, result, mode);
        Conversation saved = conversationStore.appendMessage(conv.getId(), assistant);

        return new ChatAnswer(
                saved.getId(),
                assistantId,
                saved.getTitle(),
                result.answer(),
                mode,
                result.references(),
                result.traceId(),
                System.currentTimeMillis() - start);
    }

    @Override
    public Flux<ChatStreamEvent> stream(ChatRequest request) {
        String question = requireQuestion(request);
        String mode = normalizeMode(request.getMode());
        String organId = request.getOrganId();
        List<String> categories = CategoryUtil.normalizeList(request.getCategories());

        Conversation initial = resolveConversation(request.getSessionId());
        List<Map<String, String>> history = toHistory(initial);
        String assistantId = newId();
        String traceId = TraceContext.current();
        long start = System.currentTimeMillis();
        Conversation conv = conversationStore.appendMessage(initial.getId(), userMessage(question, mode));
        String sessionId = conv.getId();
        String title = conv.getTitle();
        ChatStreamEvent meta = ChatStreamEvent.meta(sessionId, assistantId, mode, traceId, title);

        return Flux.defer(() -> {
            if ("deep".equals(mode)) {
                return streamDeep(
                        question,
                        organId,
                        categories,
                        history,
                        sessionId,
                        assistantId,
                        mode,
                        traceId,
                        title,
                        start,
                        meta);
            }
            if ("advanced".equals(mode)) {
                return streamAdvanced(
                        question,
                        organId,
                        history,
                        categories,
                        sessionId,
                        assistantId,
                        mode,
                        traceId,
                        title,
                        start,
                        meta);
            }
            if ("basic".equals(mode)) {
                return streamBasic(question, history, sessionId, assistantId, mode, traceId, title, start, meta);
            }
            return streamRag2(
                    question, organId, history, categories, sessionId, assistantId, mode, traceId, title, start, meta);
        });
    }

    private Flux<ChatStreamEvent> streamBasic(
            String question,
            List<Map<String, String>> history,
            String sessionId,
            String assistantId,
            String mode,
            String traceId,
            String title,
            long start,
            ChatStreamEvent meta) {
        StringBuilder answer = new StringBuilder();
        Flux<ChatStreamEvent> body;
        try {
            body = directChatService.stream(question, history).map(chunk -> {
                answer.append(chunk);
                return ChatStreamEvent.delta(sessionId, chunk);
            });
        } catch (RuntimeException e) {
            return Flux.just(meta, ChatStreamEvent.error(sessionId, streamErrorMessage(e)));
        }
        return Flux.concat(Flux.just(meta), body)
                .concatWith(Flux.defer(() -> {
                    String finalAnswer = answer.toString().trim();
                    if (finalAnswer.isEmpty()) {
                        finalAnswer = "根据已知信息无法回答";
                    }
                    AnswerResult result = new AnswerResult(finalAnswer, List.of(), traceId);
                    conversationStore.appendMessage(sessionId, assistantMessage(assistantId, result, mode));
                    return Flux.just(ChatStreamEvent.done(
                            sessionId, assistantId, mode, traceId, System.currentTimeMillis() - start, title));
                }))
                .onErrorResume(e -> Flux.just(ChatStreamEvent.error(sessionId, streamErrorMessage(e))));
    }

    private Flux<ChatStreamEvent> streamRag2(
            String question,
            String organId,
            List<Map<String, String>> history,
            List<String> categories,
            String sessionId,
            String assistantId,
            String mode,
            String traceId,
            String title,
            long start,
            ChatStreamEvent meta) {
        StringBuilder answer = new StringBuilder();
        List<Map<String, Object>> references = new ArrayList<>();
        AtomicBoolean failed = new AtomicBoolean(false);
        Flux<StreamResponse> source;
        try {
            source = rag2Service.askStream(question, organId, history, categories);
        } catch (RuntimeException e) {
            return Flux.just(meta, ChatStreamEvent.error(sessionId, streamErrorMessage(e)));
        }
        Flux<ChatStreamEvent> body = source.concatMap(frame -> {
            List<ChatStreamEvent> events = new ArrayList<>();
            if (frame.getReferences() != null && !frame.getReferences().isEmpty()) {
                references.clear();
                references.addAll(frame.getReferences());
                events.add(ChatStreamEvent.references(sessionId, new ArrayList<>(frame.getReferences())));
            }
            String text = frame.getText();
            if (text != null && !text.isEmpty()) {
                if (isErrorFrame(text)) {
                    failed.set(true);
                    events.add(ChatStreamEvent.error(sessionId, errorFrameMessage(text)));
                } else {
                    answer.append(text);
                    events.add(ChatStreamEvent.delta(sessionId, text));
                }
            }
            return Flux.fromIterable(events);
        });
        return Flux.concat(Flux.just(meta), body)
                .concatWith(Flux.defer(() -> {
                    if (failed.get()) {
                        return Flux.empty();
                    }
                    String finalAnswer = answer.toString().trim();
                    if (finalAnswer.isEmpty()) {
                        finalAnswer = "根据已知信息无法回答";
                    }
                    AnswerResult result = new AnswerResult(finalAnswer, new ArrayList<>(references), traceId);
                    conversationStore.appendMessage(sessionId, assistantMessage(assistantId, result, mode));
                    return Flux.just(ChatStreamEvent.done(
                            sessionId, assistantId, mode, traceId, System.currentTimeMillis() - start, title));
                }))
                .onErrorResume(e -> Flux.just(ChatStreamEvent.error(sessionId, streamErrorMessage(e))));
    }

    private Flux<ChatStreamEvent> streamAdvanced(
            String question,
            String organId,
            List<Map<String, String>> history,
            List<String> categories,
            String sessionId,
            String assistantId,
            String mode,
            String traceId,
            String title,
            long start,
            ChatStreamEvent meta) {
        StringBuilder answer = new StringBuilder();
        List<Map<String, Object>> references = new ArrayList<>();
        AtomicBoolean failed = new AtomicBoolean(false);
        Flux<StreamResponse> source;
        try {
            source = advancedRagService.askWithOrganStream(question, organId, history, categories);
        } catch (RuntimeException e) {
            return Flux.just(meta, ChatStreamEvent.error(sessionId, streamErrorMessage(e)));
        }
        Flux<ChatStreamEvent> body = source.concatMap(frame -> {
            List<ChatStreamEvent> events = new ArrayList<>();
            if (frame.getReferences() != null && !frame.getReferences().isEmpty()) {
                references.clear();
                references.addAll(frame.getReferences());
                events.add(ChatStreamEvent.references(sessionId, new ArrayList<>(frame.getReferences())));
            }
            String text = frame.getText();
            if (text != null && !text.isEmpty()) {
                if (isErrorFrame(text)) {
                    failed.set(true);
                    events.add(ChatStreamEvent.error(sessionId, errorFrameMessage(text)));
                } else {
                    answer.append(text);
                    events.add(ChatStreamEvent.delta(sessionId, text));
                }
            }
            return Flux.fromIterable(events);
        });
        return Flux.concat(Flux.just(meta), body)
                .concatWith(Flux.defer(() -> {
                    if (failed.get()) {
                        return Flux.empty();
                    }
                    String finalAnswer = answer.toString().trim();
                    if (finalAnswer.isEmpty()) {
                        finalAnswer = "根据已知信息无法回答";
                    }
                    AnswerResult result = new AnswerResult(finalAnswer, new ArrayList<>(references), traceId);
                    conversationStore.appendMessage(sessionId, assistantMessage(assistantId, result, mode));
                    return Flux.just(ChatStreamEvent.done(
                            sessionId, assistantId, mode, traceId, System.currentTimeMillis() - start, title));
                }))
                .onErrorResume(e -> Flux.just(ChatStreamEvent.error(sessionId, streamErrorMessage(e))));
    }

    private AnswerResult runDeepSync(
            String question, String organId, List<String> categories, List<Map<String, String>> history) {
        String traceId = TraceContext.current();
        List<ChatStreamEvent> events;
        try {
            events = deepThinkService
                    .think(question, organId, categories, history)
                    .collectList()
                    .block(Duration.ofSeconds(180));
        } catch (Exception e) {
            throw new AiCallException(502, "深度思考失败：" + safeMessage(e));
        }
        if (events == null) {
            throw new AiCallException(502, "深度思考没有返回结果");
        }
        StringBuilder answer = new StringBuilder();
        List<Map<String, Object>> references = new ArrayList<>();
        for (ChatStreamEvent event : events) {
            if ("references".equals(event.getType()) && event.getReferences() != null) {
                references.clear();
                references.addAll(event.getReferences());
            } else if ("delta".equals(event.getType()) && event.getText() != null) {
                answer.append(event.getText());
            } else if ("error".equals(event.getType())) {
                String err = event.getError() == null ? "未知错误" : event.getError();
                throw new AiCallException(502, "深度思考失败：" + err);
            }
        }
        String text = answer.toString().trim();
        if (text.isEmpty()) {
            text = "根据已知信息无法回答";
        }
        return new AnswerResult(text, references, traceId);
    }

    private Flux<ChatStreamEvent> streamDeep(
            String question,
            String organId,
            List<String> categories,
            List<Map<String, String>> history,
            String sessionId,
            String assistantId,
            String mode,
            String traceId,
            String title,
            long start,
            ChatStreamEvent meta) {
        StringBuilder answer = new StringBuilder();
        List<Map<String, Object>> references = new ArrayList<>();
        LinkedHashMap<String, Map<String, Object>> steps = new LinkedHashMap<>();
        AtomicBoolean failed = new AtomicBoolean(false);
        Flux<ChatStreamEvent> source;
        try {
            source = deepThinkService.think(question, organId, categories, history);
        } catch (RuntimeException e) {
            return Flux.just(meta, ChatStreamEvent.error(sessionId, streamErrorMessage(e)));
        }
        Flux<ChatStreamEvent> body = source.concatMap(event -> {
            if ("references".equals(event.getType()) && event.getReferences() != null) {
                references.clear();
                references.addAll(event.getReferences());
            } else if ("delta".equals(event.getType()) && event.getText() != null) {
                answer.append(event.getText());
            } else if ("step".equals(event.getType())) {
                Map<String, Object> step = steps.computeIfAbsent(event.getStep(), k -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("step", event.getStep());
                    m.put("title", event.getTitle());
                    m.put("status", event.getStatus());
                    m.put("detail", event.getDetail());
                    return m;
                });
                if (event.getTitle() != null) {
                    step.put("title", event.getTitle());
                }
                if (event.getStatus() != null) {
                    step.put("status", event.getStatus());
                }
                if (event.getDetail() != null) {
                    step.put("detail", event.getDetail());
                }
            } else if ("error".equals(event.getType())) {
                failed.set(true);
            }
            return Flux.just(event);
        });
        return Flux.concat(Flux.just(meta), body)
                .concatWith(Flux.defer(() -> {
                    if (failed.get()) {
                        return Flux.empty();
                    }
                    String finalAnswer = answer.toString().trim();
                    if (finalAnswer.isEmpty()) {
                        finalAnswer = "根据已知信息无法回答";
                    }
                    AnswerResult result = new AnswerResult(finalAnswer, new ArrayList<>(references), traceId);
                    ChatMessage assistant = assistantMessage(assistantId, result, mode);
                    assistant.setSteps(new ArrayList<>(steps.values()));
                    conversationStore.appendMessage(sessionId, assistant);
                    return Flux.just(ChatStreamEvent.done(
                            sessionId, assistantId, mode, traceId, System.currentTimeMillis() - start, title));
                }))
                .onErrorResume(e -> Flux.just(ChatStreamEvent.error(sessionId, streamErrorMessage(e))));
    }

    private AnswerResult answer(
            String question, String organId, List<Map<String, String>> history, String mode, List<String> categories) {
        String traceId = TraceContext.current();
        if ("basic".equals(mode)) {
            String ans = directChatService.chat(question, history);
            if (ans == null || ans.isBlank()) {
                ans = "根据已知信息无法回答";
            }
            return new AnswerResult(ans.trim(), List.of(), traceId);
        }
        if ("rag2".equals(mode)) {
            Rag2Response r = rag2Service.ask(question, organId, history, categories);
            String ans = r.getAnswer() == null || r.getAnswer().isBlank() ? "根据已知信息无法回答" : r.getAnswer();
            return new AnswerResult(ans.trim(), r.getReferences() == null ? List.of() : r.getReferences(), traceId);
        }
        AnswerResponse r = advancedRagService.askWithOrgan(question, organId, history, categories);
        String ans = r.getAnswer() == null || r.getAnswer().isBlank() ? "根据已知信息无法回答" : r.getAnswer();
        return new AnswerResult(ans.trim(), r.getReferences() == null ? List.of() : r.getReferences(), traceId);
    }

    private ChatMessage userMessage(String question, String mode) {
        return new ChatMessage(
                newId(), "user", question, mode, List.of(), TraceContext.current(), System.currentTimeMillis());
    }

    private ChatMessage assistantMessage(String id, AnswerResult result, String mode) {
        return new ChatMessage(
                id,
                "assistant",
                result.answer(),
                mode,
                result.references(),
                result.traceId(),
                System.currentTimeMillis());
    }

    private Conversation resolveConversation(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return conversationStore.create(null);
        }
        return conversationStore.get(sessionId).orElseThrow(() -> new IllegalArgumentException("会话不存在：" + sessionId));
    }

    private List<Map<String, String>> toHistory(Conversation conv) {
        List<ChatMessage> all = conv.getMessages();
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        int from = Math.max(0, all.size() - MAX_HISTORY_MESSAGES);
        List<Map<String, String>> history = new ArrayList<>();
        for (int i = from; i < all.size(); i++) {
            ChatMessage m = all.get(i);
            if (m == null || m.getContent() == null || m.getContent().isBlank()) {
                continue;
            }
            if (!"user".equals(m.getRole()) && !"assistant".equals(m.getRole())) {
                continue;
            }
            Map<String, String> turn = new LinkedHashMap<>();
            turn.put("role", m.getRole());
            turn.put("content", m.getContent());
            history.add(turn);
        }
        return history;
    }

    private String requireQuestion(ChatRequest request) {
        if (request == null
                || request.getQuestion() == null
                || request.getQuestion().isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        String q = request.getQuestion().trim();
        if (q.length() > 8000) {
            throw new IllegalArgumentException("问题过长，请控制在 8000 字以内");
        }
        return q;
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return "advanced";
        }
        String m = mode.trim().toLowerCase();
        return switch (m) {
            case "basic", "基础", "fast" -> "basic";
            case "advanced", "高级", "balanced", "advanced-rag" -> "advanced";
            case "rag2", "rag2.0", "v2", "accurate" -> "rag2";
            case "deep", "深度思考", "think", "task" -> "deep";
            default -> throw new IllegalArgumentException("不支持的问答模式：" + mode + "（可选：basic / advanced / rag2 / deep）");
        };
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String streamErrorMessage(Throwable e) {
        if (AiErrorResolver.isMissingModelKey(e)) {
            return AiErrorResolver.MISSING_API_KEY_HINT;
        }
        if (AiErrorResolver.isQdrantUnavailable(e)) {
            return AiErrorResolver.QDRANT_UNAVAILABLE_HINT;
        }
        return safeMessage(e);
    }

    private static String safeMessage(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
    }

    /** RAG 服务把流式异常包装成正文帧（"生成回答时发生错误：..."），工作台应转成 error 事件而不是保存成答案。 */
    private static boolean isErrorFrame(String text) {
        return text.startsWith("生成回答时发生错误：") || text.startsWith("检索资料时发生错误：");
    }

    private static String errorFrameMessage(String text) {
        int idx = text.indexOf('：');
        String msg = idx >= 0 ? text.substring(idx + 1).trim() : text.trim();
        return msg.isEmpty() ? text : msg;
    }

    private record AnswerResult(String answer, List<Map<String, Object>> references, String traceId) {}
}
