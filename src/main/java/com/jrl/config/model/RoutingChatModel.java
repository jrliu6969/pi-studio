package com.jrl.config.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 多供应商聊天模型路由。
 *
 * <p>三个 starter 同时在 classpath 时会产生 dashscopeChatModel / openAiChatModel / ollamaChatModel
 * 三个 Bean，导致 ChatClientAutoConfiguration 注入歧义。这里提供一个 {@code @Primary} 的
 * ChatModel，把所有调用委托给当前配置选中的供应商，业务层始终只看到这一个 Bean。</p>
 *
 * <p>关键点：用 ApplicationContext 按名称懒解析，只创建当前供应商的模型。
 * 若构造时急切注入全部三个，未选中供应商（如无 Key 的 DashScope）会在启动时直接抛错，
 * 导致无法切换到其他供应商。</p>
 */
@Component
@Primary
public class RoutingChatModel implements ChatModel {

    private static final Logger logger = LoggerFactory.getLogger(RoutingChatModel.class);

    private final ModelRouterProperties properties;
    private final ApplicationContext context;

    public RoutingChatModel(ModelRouterProperties properties, ApplicationContext context) {
        this.properties = properties;
        this.context = context;
        logger.info("[模型路由] ChatModel 已就绪，当前供应商={}", properties.getAiProvider());
    }

    private String beanName() {
        return switch (properties.provider()) {
            case OPENAI -> "openAiChatModel";
            case OLLAMA -> "ollamaChatModel";
            default -> "dashscopeChatModel";
        };
    }

    private ChatModel delegate() {
        String name = beanName();
        try {
            return context.getBean(name, ChatModel.class);
        } catch (Exception e) {
            throw new IllegalStateException("当前供应商 " + properties.getAiProvider()
                    + " 的聊天模型未装配（Bean: " + name + "），请检查对应配置", e);
        }
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return delegate().call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return delegate().stream(prompt);
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return delegate().getDefaultOptions();
    }
}
