package com.jrl.store;

import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StoreConfigTest {

    @Test
    @DisplayName("type=memory 使用本地内存并可被健康信息识别")
    void memoryType() {
        StoreProperties p = new StoreProperties();
        p.setType("memory");
        KeyValueStore store = new StoreConfig().keyValueStore(p);
        assertInstanceOf(InMemoryKeyValueStore.class, store);
        assertEquals("memory", store.backend());
    }

    @Test
    @DisplayName("type=auto 且未配置密码时临时降级本地内存")
    void autoFallbackWithoutPassword() {
        StoreProperties p = new StoreProperties();
        p.setType("auto");
        p.setPassword("");
        KeyValueStore store = new StoreConfig().keyValueStore(p);
        assertInstanceOf(InMemoryKeyValueStore.class, store);
    }

    @Test
    @DisplayName("禁止降级且无密码时启动失败")
    void strictModeFails() {
        StoreProperties p = new StoreProperties();
        p.setType("mysql");
        p.setPassword("");
        p.setFallbackToMemory(false);
        assertThrows(IllegalStateException.class, () -> new StoreConfig().keyValueStore(p));
    }

    @Test
    @DisplayName("MySQL 连接失败且禁止降级时：报错信息绝不能包含数据库密码")
    void connectionFailureNeverLeaksPassword() {
        StoreProperties p = new StoreProperties();
        p.setType("mysql");
        p.setFallbackToMemory(false);
        p.setHost("127.0.0.1");
        p.setPort(1);
        p.setPassword("db-password-should-never-appear");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new StoreConfig().keyValueStore(p));
        assertFalse(String.valueOf(ex.getMessage()).contains("db-password-should-never-appear"));
    }

    @Test
    @DisplayName("默认配置为通用本地值，不包含任何内网地址或密码")
    void defaultsAreGeneric() {
        StoreProperties p = new StoreProperties();
        assertEquals("localhost", p.getHost());
        assertEquals("pi_studio", p.getDatabase());
        assertEquals("pi_studio", p.getUsername());
        assertTrue(p.getPassword() == null || p.getPassword().isEmpty());
        assertFalse(p.jdbcUrl().contains("password"));
        assertFalse(p.jdbcUrl().contains("192.168."));
    }

    @Test
    @DisplayName("异常信息脱敏：包含密码片段时替换为 ***")
    void redactPassword() {
        String masked = StoreConfig.redact("connect failed: pass=top-secret-123", "top-secret-123");
        assertEquals("connect failed: pass=***", masked);
        assertEquals("no-secret", StoreConfig.redact("no-secret", ""));
    }
}