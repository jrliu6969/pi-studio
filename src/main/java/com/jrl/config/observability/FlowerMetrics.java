package com.jrl.config.observability;

import com.jrl.service.FlowerService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/** 把识花熔断/缓存状态映射为 Micrometer 指标，供 /actuator/metrics 与前端消费。 */
@Component
public class FlowerMetrics implements MeterBinder {

    private final FlowerService flowerService;

    public FlowerMetrics(FlowerService flowerService) {
        this.flowerService = flowerService;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("flower.cache.entries", flowerService, FlowerService::getCacheSize)
                .description("识花图片缓存条目数")
                .register(registry);
        Gauge.builder("flower.circuit.open", flowerService, s -> s.isCircuitOpen() ? 1 : 0)
                .description("识花熔断器是否打开（1=打开）")
                .register(registry);
        Gauge.builder("flower.failures.consecutive", flowerService, FlowerService::getConsecutiveFailures)
                .description("识花连续失败次数")
                .register(registry);
    }
}
