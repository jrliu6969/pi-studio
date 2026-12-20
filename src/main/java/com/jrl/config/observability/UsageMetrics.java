package com.jrl.config.observability;

import com.jrl.observability.AiUsageMeter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/** 把应用侧额度统计映射为指标，供 /actuator/metrics 与前端额度面板消费。 */
@Component
public class UsageMetrics implements MeterBinder {

    private final AiUsageMeter meter;

    public UsageMetrics(AiUsageMeter meter) {
        this.meter = meter;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("ai.usage.requests.today", meter, m -> m.getTodaySnapshot().totalRequests)
                .description("今日应用侧模型调用次数（估算）")
                .register(registry);
        Gauge.builder("ai.usage.percent.today", meter, m -> m.getTodaySnapshot().usagePercent)
                .description("今日预算占用百分比")
                .register(registry);
        Gauge.builder("ai.usage.failures.today", meter, m -> m.getTodaySnapshot().failures)
                .description("今日失败调用次数")
                .register(registry);
    }
}
