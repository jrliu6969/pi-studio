package com.jrl.cache;

import com.jrl.common.AnswerResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnswerCacheTest {

    private AnswerCache cache;

    @BeforeEach
    void setUp() {
        cache = new AnswerCache();
        ReflectionTestUtils.setField(cache, "ttlMinutes", 5L);
    }

    @Test
    @DisplayName("put/get 命中，统计命中率")
    void hitMiss() {
        AnswerResponse r = new AnswerResponse("月季", List.of(Map.of("filename", "a.pdf")));
        assertNull(cache.get("k1"));
        cache.put("k1", r);
        AnswerResponse got = cache.get("k1");
        assertNotNull(got);
        assertEquals("月季", got.getAnswer());
        assertEquals(1, cache.getHits());
        assertEquals(1, cache.getMisses());
        assertEquals(0.5, cache.getHitRate(), 0.001);
    }

    @Test
    @DisplayName("过期条目不返回")
    void expired() {
        AnswerResponse r = new AnswerResponse("答案", List.of());
        // TTL 设为负数有效期内立即过期：put 内部 ttl<=0 时用 5 分钟，故直接改 expireAt
        cache.put("k", r);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> inner =
                (java.util.Map<String, Object>) ReflectionTestUtils.getField(cache, "cache");
        Object entry = inner.get("k");
        ReflectionTestUtils.setField(entry, "expireAt", System.currentTimeMillis() - 1000L);
        assertNull(cache.get("k"), "过期条目应返回 null");
    }

    @Test
    @DisplayName("cacheable 排除兜底与失败文本")
    void cacheable() {
        assertTrue(AnswerCache.cacheable(new AnswerResponse("月季", List.of())));
        assertFalse(AnswerCache.cacheable(new AnswerResponse("根据已知信息无法回答", List.of())));
        assertFalse(AnswerCache.cacheable(new AnswerResponse("生成回答时发生错误：x", List.of())));
        assertFalse(AnswerCache.cacheable(null));
    }

    @Test
    @DisplayName("clear 清空条目与统计")
    void clear() {
        cache.put("k", new AnswerResponse("a", List.of()));
        cache.get("k");
        cache.clear();
        assertEquals(0, cache.size());
        assertEquals(0, cache.getHits());
        assertEquals(0, cache.getMisses());
    }

    @Test
    @DisplayName("超过 maxEntries 时淘汰最旧条目，容量有界")
    void boundedCapacity() {
        ReflectionTestUtils.setField(cache, "maxEntries", 2);
        cache.put("k1", new AnswerResponse("a1", List.of()));
        cache.put("k2", new AnswerResponse("a2", List.of()));
        cache.put("k3", new AnswerResponse("a3", List.of()));
        assertEquals(2, cache.size());
        assertNull(cache.get("k1"), "应淘汰最早过期的条目");
        assertNotNull(cache.get("k3"));
    }
}
