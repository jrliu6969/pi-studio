package com.jrl.config.observability;

import com.jrl.config.model.ModelRouterProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * DashScope 配置健康指标：检查 API Key 是否已配置，并展示聊天/向量模型。
 *
 * <p>只在 dashscope 为当前供应商时才评估 Key 有效性；切换到 openai/ollama 时
 * 该指标报告 UP（未启用），不拖垮整体健康。仅静态检查，不发起真实模型调用。</p>
 * 健康名：dashScopeHealthIndicator → "dashScope"。
 */
@Component("dashScopeHealthIndicator")
public class DashScopeHealthIndicator implements HealthIndicator {

    private final ModelRouterProperties routerProperties;

    @Value("${spring.ai.dashscope.api-key:}")
    private String apiKey;

    @Value("${spring.ai.dashscope.chat.options.model:}")
    private String chatModel;

    @Value("${spring.ai.dashscope.embedding.options.model:}")
    private String embeddingModel;

    public DashScopeHealthIndicator(ModelRouterProperties routerProperties) {
        this.routerProperties = routerProperties;
    }

    @Override
    public Health health() {
        boolean active = routerProperties.provider() == ModelRouterProperties.Provider.DASHSCOPE;
        boolean configured = apiKey != null && !apiKey.isBlank() && !apiKey.contains("placeholder");

        Health.Builder builder;
        if (!active) {
            builder = Health.up().withDetail("reason", "当前未启用 DashScope");
        } else if (configured) {
            builder = Health.up();
        } else {
            builder = Health.down().withDetail("reason", "DASHSCOPE_API_KEY 未配置（使用占位值）");
        }
        return builder
                .withDetail("active", active)
                .withDetail("apiKeyConfigured", configured)
                .withDetail("chatModel", chatModel)
                .withDetail("embeddingModel", embeddingModel)
                .build();
    }
}
