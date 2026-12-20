package com.jrl.config.observability;

import com.jrl.config.model.ModelRouterProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 模型路由健康指标：展示当前激活的供应商与各用途模型，便于确认"配置即接入"是否生效。
 * 健康名：modelRouterHealthIndicator → "modelRouter"。
 */
@Component("modelRouterHealthIndicator")
public class ModelRouterHealthIndicator implements HealthIndicator {

    private final ModelRouterProperties properties;

    public ModelRouterHealthIndicator(ModelRouterProperties properties) {
        this.properties = properties;
    }

    @Override
    public Health health() {
        ModelRouterProperties.Provider provider = properties.provider();
        return Health.up()
                .withDetail("provider", provider.name().toLowerCase())
                .withDetail("chatModel", properties.getChatModel())
                .withDetail("visionModel", properties.getVisionModel())
                .withDetail("embeddingModel", properties.getEmbeddingModel())
                .withDetail(
                        "rerankEnabled",
                        properties.isRerankEnabled() && provider == ModelRouterProperties.Provider.DASHSCOPE)
                .withDetail("switchHint", "改 app.ai-provider 或 -DAI_PROVIDER=openai|ollama 切换供应商，重启生效")
                .build();
    }
}
