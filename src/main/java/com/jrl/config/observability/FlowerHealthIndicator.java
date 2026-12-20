package com.jrl.config.observability;

import com.jrl.service.FlowerService;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 识花服务健康指标：暴露缓存条目数、熔断状态、连续失败次数、当前视觉模型。
 *
 * <p>健康名由 Bean 名前缀决定：flowerHealthIndicator → "flower"。
 * 熔断打开时不下调为 DOWN（这是保护态、服务仍可用），改用 status "UP" + 详情提示，
 * 避免监控误报；仅当配置明显异常时才 DOWN。</p>
 */
@Component("flowerHealthIndicator")
public class FlowerHealthIndicator implements HealthIndicator {

    private final FlowerService flowerService;

    @Value("${flower.model:qwen3-vl-plus}")
    private String model;

    @Value("${flower.ai-timeout-seconds:8}")
    private long timeoutSeconds;

    public FlowerHealthIndicator(FlowerService flowerService) {
        this.flowerService = flowerService;
    }

    @Override
    public Health health() {
        try {
            Health.Builder builder = flowerService.isCircuitOpen()
                    ? Health.up().withDetail("state", "CIRCUIT_OPEN")
                    : Health.up().withDetail("state", "READY");
            return builder
                    .withDetail("model", model)
                    .withDetail("cacheEntries", flowerService.getCacheSize())
                    .withDetail("consecutiveFailures", flowerService.getConsecutiveFailures())
                    .withDetail("timeoutSeconds", timeoutSeconds)
                    .build();
        } catch (Exception e) {
            return Health.down(e).build();
        }
    }
}
