package com.jrl.feedback;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackServiceTest {

    private FeedbackService service;

    @BeforeEach
    void setUp() {
        service = new FeedbackService(new InMemoryKeyValueStore(), new ObjectMapper());
    }

    private FeedbackRecord record(String rating, String mode) {
        FeedbackRecord r = new FeedbackRecord();
        r.setRating(rating);
        r.setMode(mode);
        r.setQuestion("问题");
        r.setAnswer("答案");
        r.setSessionId("s1");
        r.setMessageId("m1");
        return r;
    }

    @Test
    @DisplayName("提交反馈并统计好评率与模式分布")
    void submitAndStats() {
        FeedbackRecord saved = service.submit(record("up", "advanced"));
        assertNotNull(saved.getId());
        assertTrue(saved.getCreatedAt() > 0);
        service.submit(record("up", "advanced"));
        service.submit(record("down", "rag2"));

        assertEquals(3, service.list(10).size());
        Map<String, Object> stats = service.stats();
        assertEquals(3, stats.get("total"));
        assertEquals(2, stats.get("up"));
        assertEquals(1, stats.get("down"));
        assertEquals(0.667, (Double) stats.get("upRate"), 0.001);
        @SuppressWarnings("unchecked")
        Map<String, Object> byMode = (Map<String, Object>) stats.get("byMode");
        assertTrue(byMode.containsKey("advanced"));
        assertTrue(byMode.containsKey("rag2"));
    }

    @Test
    @DisplayName("非法 rating 被拒绝")
    void invalidRating() {
        assertThrows(IllegalArgumentException.class, () -> service.submit(record("meh", "basic")));
        assertThrows(IllegalArgumentException.class, () -> service.submit(null));
    }
}