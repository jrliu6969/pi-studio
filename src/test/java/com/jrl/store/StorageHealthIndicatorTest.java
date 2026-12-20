package com.jrl.store;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.config.observability.StorageHealthIndicator;
import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

class StorageHealthIndicatorTest {

    @Test
    @DisplayName("内存模式：健康状态仍为 UP，但标记 durable=false 并提示重启丢数据")
    void memoryBackend() {
        Health health = new StorageHealthIndicator(new InMemoryKeyValueStore()).health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals("memory", health.getDetails().get("backend"));
        assertEquals(false, health.getDetails().get("durable"));
        assertTrue(String.valueOf(health.getDetails().get("message")).contains("重启"));
    }

    @Test
    @DisplayName("MySQL 模式：标记 durable=true")
    void mysqlBackend() {
        KeyValueStore mysql = new InMemoryKeyValueStore() {
            @Override
            public String backend() {
                return "mysql";
            }
        };
        Health health = new StorageHealthIndicator(mysql).health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals("mysql", health.getDetails().get("backend"));
        assertEquals(true, health.getDetails().get("durable"));
    }
}
