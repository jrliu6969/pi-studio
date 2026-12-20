package com.jrl.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Agent 会话记忆：按 sessionId 存多轮消息，落在 KeyValueStore（MySQL）。
 *
 * <p>与前端传 history 的方式并存：传了 sessionId 就从服务端读取并自动追加，
 * 不传则完全沿用原有请求级 history，零破坏性。
 */
@Component
public class AgentMemory {

    private static final String NS = "agent_sessions";
    private static final TypeReference<List<Map<String, String>>> LIST_TYPE = new TypeReference<>() {};

    private final KeyValueStore store;
    private final ObjectMapper mapper;

    public AgentMemory(KeyValueStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    /** 读取会话消息；不存在返回空列表。 */
    public List<Map<String, String>> load(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return new ArrayList<>();
        }
        return store.get(NS, key(sessionId))
                .map(raw -> {
                    try {
                        return new ArrayList<>(mapper.readValue(raw, LIST_TYPE));
                    } catch (Exception e) {
                        return new ArrayList<Map<String, String>>();
                    }
                })
                .orElseGet(ArrayList::new);
    }

    /** 覆盖保存会话消息。 */
    public void save(String sessionId, List<Map<String, String>> messages) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        try {
            store.put(NS, key(sessionId), mapper.writeValueAsString(messages));
        } catch (Exception e) {
            throw new IllegalStateException("保存 Agent 会话失败", e);
        }
    }

    /** 追加一轮 user/assistant 消息。 */
    public void append(String sessionId, String question, String answer) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        List<Map<String, String>> messages = load(sessionId);
        messages.add(turn("user", question));
        messages.add(turn("assistant", answer));
        save(sessionId, messages);
    }

    public void clear(String sessionId) {
        if (sessionId != null && !sessionId.isBlank()) {
            store.delete(NS, key(sessionId));
        }
    }

    /** 会话列表：返回 sessionId 与消息条数。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        store.entries(NS).forEach((k, raw) -> {
            try {
                List<Map<String, String>> messages = mapper.readValue(raw, LIST_TYPE);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("sessionId", k);
                item.put("turns", messages.size() / 2);
                item.put(
                        "lastMessage",
                        messages.isEmpty()
                                ? ""
                                : messages.get(messages.size() - 1).get("content"));
                out.add(item);
            } catch (Exception ignored) {
            }
        });
        return out;
    }

    private static Map<String, String> turn(String role, String content) {
        Map<String, String> turn = new LinkedHashMap<>();
        turn.put("role", role);
        turn.put("content", content == null ? "" : content);
        return turn;
    }

    private static String key(String sessionId) {
        return sessionId;
    }
}
