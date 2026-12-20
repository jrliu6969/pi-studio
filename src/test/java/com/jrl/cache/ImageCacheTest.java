package com.jrl.cache;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** ImageCache 纯单元测试：put/get/过期/删除/清空，不依赖 Spring 容器。 */
class ImageCacheTest {

    private ImageCache cache;

    @BeforeEach
    void setUp() {
        cache = new ImageCache();
        cache.clear();
    }

    @Test
    @DisplayName("put 后 get 命中，size 增加")
    void putAndGet() {
        assertEquals(0, cache.size());
        cache.put("k1", "result-1");
        assertEquals(1, cache.size());
        assertEquals("result-1", cache.get("k1"));
    }

    @Test
    @DisplayName("未命中返回 null")
    void miss() {
        assertNull(cache.get("missing"));
    }

    @Test
    @DisplayName("自定义 TTL 过期后 get 返回 null 并移除条目")
    void expired() throws InterruptedException {
        cache.put("k2", "r2", 30);
        assertEquals("r2", cache.get("k2"));
        Thread.sleep(60);
        assertNull(cache.get("k2"), "过期后应返回 null");
        assertEquals(0, cache.size(), "过期条目应在 get 时被移除");
    }

    @Test
    @DisplayName("覆盖写同一 key 只保留最新值")
    void overwrite() {
        cache.put("k3", "old");
        cache.put("k3", "new");
        assertEquals(1, cache.size());
        assertEquals("new", cache.get("k3"));
    }

    @Test
    @DisplayName("remove 删除指定 key")
    void remove() {
        cache.put("k4", "r4");
        cache.remove("k4");
        assertNull(cache.get("k4"));
        assertEquals(0, cache.size());
    }

    @Test
    @DisplayName("clear 清空所有")
    void clear() {
        cache.put("a", "1");
        cache.put("b", "2");
        assertEquals(2, cache.size());
        cache.clear();
        assertEquals(0, cache.size());
    }

    @Test
    @DisplayName("超过 maxEntries 时淘汰最旧条目，容量有界")
    void boundedCapacity() {
        ReflectionTestUtils.setField(cache, "maxEntries", 2);
        cache.put("a", "1");
        cache.put("b", "2");
        cache.put("c", "3");
        assertEquals(2, cache.size());
        assertNull(cache.get("a"), "应淘汰最早过期的条目");
        assertEquals("3", cache.get("c"));
    }
}
