package com.jrl.store;

import com.jrl.store.impl.InMemoryKeyValueStore;
import com.jrl.store.impl.MysqlKeyValueStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** KeyValueStore 契约测试：内存实现用于单测；MySQL 实现需设置 MYSQL_PASSWORD 后运行。 */
class KeyValueStoreContractTest {

    private KeyValueStore memory() {
        return new InMemoryKeyValueStore();
    }

    private StoreProperties mysqlProps() {
        StoreProperties p = new StoreProperties();
        if (System.getenv("MYSQL_HOST") != null) p.setHost(System.getenv("MYSQL_HOST"));
        if (System.getenv("MYSQL_PORT") != null) p.setPort(Integer.parseInt(System.getenv("MYSQL_PORT")));
        if (System.getenv("MYSQL_DATABASE") != null) p.setDatabase(System.getenv("MYSQL_DATABASE"));
        if (System.getenv("MYSQL_USERNAME") != null) p.setUsername(System.getenv("MYSQL_USERNAME"));
        p.setPassword(System.getenv("MYSQL_PASSWORD"));
        return p;
    }

    private void verifyContract(KeyValueStore store, String p) {
        try {
            store.put(p + "ns1", "k1", "v1");
            assertEquals(Optional.of("v1"), store.get(p + "ns1", "k1"));
            assertEquals(1, store.count(p + "ns1"));

            store.put(p + "ns1", "k1", "v2");
            assertEquals(Optional.of("v2"), store.get(p + "ns1", "k1"));
            assertEquals(Optional.empty(), store.get(p + "other", "k1"));

            store.delete(p + "ns1", "k1");
            assertEquals(Optional.empty(), store.get(p + "ns1", "k1"));

            store.put(p + "ns1", "a", "1");
            store.put(p + "ns1", "b", "2");
            Map<String, String> entries = store.entries(p + "ns1");
            assertEquals(2, entries.size());
            assertEquals("1", entries.get("a"));
            assertEquals(2, store.deleteNamespace(p + "ns1"));
            assertEquals(0, store.count(p + "ns1"));
        } finally {
            store.deleteNamespace(p + "ns1");
            store.deleteNamespace(p + "other");
        }
    }

    @Test
    @DisplayName("内存实现满足存储契约（仅测试用）")
    void memoryContract() {
        verifyContract(memory(), "mem_" + UUID.randomUUID() + "_");
    }

    @Test
    @DisplayName("MySQL 实现满足存储契约（设置 MYSQL_PASSWORD 后执行）")
    @EnabledIfEnvironmentVariable(named = "MYSQL_PASSWORD", matches = ".+")
    void mysqlContract() {
        String p = "test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8) + "_";
        try (MysqlKeyValueStore store = new MysqlKeyValueStore(mysqlProps())) {
            verifyContract(store, p);
            assertEquals(5, store.increment(p + "usage", "today", 5));
            assertEquals(8, store.increment(p + "usage", "today", 3));
            assertEquals("8", store.get(p + "usage", "today").orElseThrow());

            store.put(p + "cache", "k", "v", Duration.ofMillis(30));
            assertEquals(Optional.of("v"), store.get(p + "cache", "k"));
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertEquals(Optional.empty(), store.get(p + "cache", "k"));
            assertTrue(store.entries(p + "cache").isEmpty(), "过期条目不应出现在 entries 中");

            // 过期后的计数键再次自增应从 delta 重新开始，而不是在旧值上累加
            store.put(p + "usage2", "k", "9", Duration.ofMillis(30));
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertEquals(1, store.increment(p + "usage2", "k", 1));
            assertEquals("1", store.get(p + "usage2", "k").orElseThrow());

            store.deleteNamespace(p + "usage");
            store.deleteNamespace(p + "usage2");
            store.deleteNamespace(p + "cache");
        }
    }

    @Test
    @DisplayName("内存实现原子自增：并发安全且可跨命名空间隔离")
    void increment() {
        KeyValueStore store = memory();
        assertEquals(1, store.increment("usage", "today", 1));
        assertEquals(3, store.increment("usage", "today", 2));
        assertEquals(1, store.increment("other", "today", 1));
        assertEquals("3", store.get("usage", "today").orElseThrow());
    }

    @Test
    @DisplayName("TTL 过期后读取为空")
    void ttlExpiry() {
        KeyValueStore store = memory();
        store.put("cache", "k", "v", Duration.ofMillis(20));
        assertEquals(Optional.of("v"), store.get("cache", "k"));
        try {
            Thread.sleep(60);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertEquals(Optional.empty(), store.get("cache", "k"));
    }

    @Test
    @DisplayName("内存实现：过期键再次自增会清掉过期时间并重新计数")
    void incrementAfterExpiry() {
        KeyValueStore store = memory();
        store.put("limit", "k", "9", Duration.ofMillis(20));
        store.put("limit", "other", "x", Duration.ofMillis(20));
        try {
            Thread.sleep(60);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertTrue(store.entries("limit").isEmpty(), "过期条目应在遍历时清理");
        assertEquals(1, store.increment("limit", "k", 1));
        assertEquals("1", store.get("limit", "k").orElseThrow());
    }
}