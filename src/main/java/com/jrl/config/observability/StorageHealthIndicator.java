package com.jrl.config.observability;

import com.jrl.store.KeyValueStore;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 业务存储健康指示：明确当前是 MySQL 持久化还是本地内存降级。
 * 内存模式仍然 UP（应用可用），但 durable=false 并附带重启丢数据提醒。
 */
@Component("storageHealthIndicator")
public class StorageHealthIndicator implements HealthIndicator {

    private final KeyValueStore store;

    public StorageHealthIndicator(KeyValueStore store) {
        this.store = store;
    }

    @Override
    public Health health() {
        String backend = store.backend();
        boolean durable = "mysql".equals(backend);
        return Health.up()
                .withDetail("backend", backend)
                .withDetail("durable", durable)
                .withDetail("message", durable
                        ? "MySQL 持久化存储已启用"
                        : "当前为本地内存存储（未配置或无法连接 MySQL），重启后会话/账号/反馈等数据会丢失")
                .build();
    }
}