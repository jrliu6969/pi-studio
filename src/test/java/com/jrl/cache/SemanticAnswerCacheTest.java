package com.jrl.cache;

import com.jrl.common.AnswerResponse;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SemanticAnswerCacheTest {

    private SemanticAnswerCache cache(boolean enabled, double threshold) {
        SemanticAnswerCache c = new SemanticAnswerCache();
        ReflectionTestUtils.setField(c, "enabled", enabled);
        ReflectionTestUtils.setField(c, "threshold", threshold);
        ReflectionTestUtils.setField(c, "ttlMinutes", 10L);
        ReflectionTestUtils.setField(c, "maxEntries", 500);
        return c;
    }

    private AnswerResponse answer(String text) {
        return new AnswerResponse(text, List.of());
    }

    @Test
    void cosineOfIdenticalVectorsIsOne() {
        var a = java.util.Map.of("月季", 2, "浇水", 1);
        assertEquals(1.0, SemanticAnswerCache.cosine(a, a), 1e-9);
    }

    @Test
    void cosineOfDisjointVectorsIsZero() {
        assertEquals(0.0, SemanticAnswerCache.cosine(
                java.util.Map.of("月季", 2), java.util.Map.of("病害", 3)), 1e-9);
    }

    @Test
    void similarQuestionHitsCache() {
        SemanticAnswerCache c = cache(true, 0.5);
        c.put("月季怎么浇水", "demo", answer("每周浇水两次"));
        AnswerResponse hit = c.get("月季如何浇水", "demo");
        assertNotNull(hit, "相近问法应命中语义缓存");
        assertEquals("每周浇水两次", hit.getAnswer());
        assertEquals(1, c.getHits());
    }

    @Test
    void differentQuestionMisses() {
        SemanticAnswerCache c = cache(true, 0.8);
        c.put("月季怎么浇水", "demo", answer("每周浇水两次"));
        assertNull(c.get("玫瑰病害如何防治", "demo"));
    }

    @Test
    void tenantIsolation() {
        SemanticAnswerCache c = cache(true, 0.5);
        c.put("月季怎么浇水", "tenantA", answer("A的答案"));
        assertNull(c.get("月季怎么浇水", "tenantB"), "不同租户不应互相命中");
    }

    @Test
    void disabledCacheAlwaysMisses() {
        SemanticAnswerCache c = cache(false, 0.5);
        c.put("月季怎么浇水", "demo", answer("每周浇水两次"));
        assertNull(c.get("月季怎么浇水", "demo"));
    }

    @Test
    void fallbackAnswerIsNotCached() {
        SemanticAnswerCache c = cache(true, 0.5);
        c.put("无法回答的问题", "demo", answer("根据已知信息无法回答"));
        assertEquals(0, c.size(), "兜底答案不应进缓存");
    }
}
