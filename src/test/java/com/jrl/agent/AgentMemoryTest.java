package com.jrl.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentMemoryTest {

    private AgentMemory memory(KeyValueStore store) {
        return new AgentMemory(store, new ObjectMapper());
    }

    @Test
    @DisplayName("追加两轮后 load 返回 4 条消息")
    void appendAndLoad() {
        AgentMemory m = memory(new InMemoryKeyValueStore());
        m.append("s1", "问题1", "回答1");
        m.append("s1", "问题2", "回答2");
        List<Map<String, String>> messages = m.load("s1");
        assertEquals(4, messages.size());
        assertEquals("问题1", messages.get(0).get("content"));
        assertEquals("回答2", messages.get(3).get("content"));
    }

    @Test
    @DisplayName("会话列表显示轮数")
    void list() {
        AgentMemory m = memory(new InMemoryKeyValueStore());
        m.append("s1", "q", "a");
        m.append("s2", "q", "a");
        assertEquals(2, m.list().size());
        assertTrue(m.list().stream().anyMatch(x -> "s1".equals(x.get("sessionId")) && (int) x.get("turns") == 1));
    }

    @Test
    @DisplayName("清空会话后为空；空白 sessionId 被忽略")
    void clearAndBlank() {
        AgentMemory m = memory(new InMemoryKeyValueStore());
        m.append("s1", "q", "a");
        m.clear("s1");
        assertTrue(m.load("s1").isEmpty());
        m.append("  ", "q", "a");
        assertTrue(m.list().isEmpty());
    }
}
