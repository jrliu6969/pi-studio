package com.jrl.agent;

import com.jrl.common.AiCallException;
import com.jrl.config.model.ModelOptionsFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent 编排实现：把注册好的工具交给模型，由模型自主决定调用，
 * Spring AI 负责"模型→工具→模型"的多轮循环；本类负责对话历史、轨迹采集与异常降级。
 */
@Service
public class AgentServiceImpl implements AgentService {

    private static final Logger logger = LoggerFactory.getLogger(AgentServiceImpl.class);

    private static final String SYSTEM_PROMPT = """
            你是一个智能助手，可以调用工具来完成用户的请求。可用能力包括：拍照识花、知识库问答、
            知识库文档检索、系统状态查询。请根据用户问题判断是否需要调用工具：
            - 涉及具体花卉识别、知识库资料、文档内容、服务运行状态时，必须调用对应工具，不要凭空编造。
            - 用户提供了图片路径并问"这是什么花"时，调用识花工具。
            - 普通寒暄、常识问答无需调用工具，直接回答。
            调用工具后，基于工具返回的结果用中文作答；若工具返回失败，如实告知用户并给出建议。
            回答要简洁、准确、友好。
            """;

    private final ChatClient chatClient;
    private final AgentTools agentTools;
    private final ToolTraceContext traceContext;
    private final ModelOptionsFactory optionsFactory;
    private final AgentProperties properties;

    /** 应用侧额度统计；单测 new 构造时为 null，空值保护。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    public AgentServiceImpl(ChatClient.Builder builder, AgentTools agentTools,
                            ToolTraceContext traceContext, ModelOptionsFactory optionsFactory,
                            AgentProperties properties) {
        this.agentTools = agentTools;
        this.traceContext = traceContext;
        this.optionsFactory = optionsFactory;
        this.properties = properties;
        this.chatClient = builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultTools(agentTools)
                .build();
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    @Override
    public AgentResponse chat(String question, List<Map<String, String>> history) {
        checkEnabled();
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        List<Message> messages = buildMessages(question, history);
        traceContext.begin();
        try {
            ChatOptions options = optionsFactory.chatOptions(null, properties.getTemperature());
            String answer = chatClient.prompt()
                    .messages(messages)
                    .options(options.mutate())
                    .call()
                    .content();
            if (answer == null || answer.isBlank()) {
                answer = "抱歉，我暂时无法回答这个问题，请换个说法试试。";
            }
            if (usageMeter != null) {
                usageMeter.recordChat("agent", question, true);
            }
            return new AgentResponse(answer, traceContext.end());
        } catch (Exception e) {
            traceContext.end(); // 清理，避免串台
            if (usageMeter != null) {
                usageMeter.recordChat("agent", question, false);
            }
            logger.warn("[Agent] 对话失败: {}", e.getMessage());
            throw new AiCallException(502, "智能助手暂时不可用：" + safeMessage(e));
        }
    }

    @Override
    public Flux<String> chatStream(String question, List<Map<String, String>> history) {
        checkEnabled();
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        List<Message> messages = buildMessages(question, history);
        ChatOptions options = optionsFactory.chatOptions(null, properties.getTemperature());
        // 流式下工具由模型在内部循环执行；轨迹同样经 ThreadLocal 采集，
        // 但流结束时统一没法回传轨迹对象，故流式以文本为准（轨迹在非流式接口展示）。
        traceContext.begin();
        java.util.concurrent.atomic.AtomicBoolean usageRecorded =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        return chatClient.prompt()
                .messages(messages)
                .options(options.mutate())
                .stream()
                .content()
                .doOnNext(chunk -> { /* 逐块输出，无需处理 */ })
                .doOnError(e -> {
                    traceContext.end();
                    if (usageMeter != null && usageRecorded.compareAndSet(false, true)) {
                        usageMeter.recordChat("agent", question, false);
                    }
                    logger.warn("[Agent] 流式对话失败: {}", e.getMessage());
                })
                .doOnComplete(() -> {
                    traceContext.end();
                    if (usageMeter != null && usageRecorded.compareAndSet(false, true)) {
                        usageMeter.recordChat("agent", question, true);
                    }
                })
                .doOnCancel(() -> {
                    traceContext.end();
                    if (usageMeter != null && usageRecorded.compareAndSet(false, true)) {
                        usageMeter.recordChat("agent", question, false);
                    }
                });
    }

    private void checkEnabled() {
        if (!properties.isEnabled()) {
            throw new AiCallException(503, "智能助手已在配置中关闭（app.agent.enabled=false）");
        }
    }

    /** 构造多轮消息：历史 + 当前问题，超长历史截断。 */
    private List<Message> buildMessages(String question, List<Map<String, String>> history) {
        List<Message> messages = new ArrayList<>();
        if (history != null) {
            for (Map<String, String> turn : history) {
                if (turn == null) continue;
                String role = turn.get("role");
                String content = turn.get("content");
                if (content == null || content.isBlank()) continue;
                if ("user".equalsIgnoreCase(role)) {
                    messages.add(new UserMessage(content));
                } else if ("assistant".equalsIgnoreCase(role)) {
                    messages.add(new AssistantMessage(content));
                }
            }
        }
        int maxMessages = properties.getMaxHistoryTurns() * 2;
        if (messages.size() > maxMessages) {
            messages = new ArrayList<>(messages.subList(messages.size() - maxMessages, messages.size()));
        }
        messages.add(new UserMessage(question));
        return messages;
    }

    private String safeMessage(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isBlank()) return e.getClass().getSimpleName();
        return m.length() > 160 ? m.substring(0, 160) + "…" : m;
    }
}
