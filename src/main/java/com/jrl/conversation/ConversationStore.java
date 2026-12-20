package com.jrl.conversation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 会话存储：落在 KeyValueStore（MySQL）。
 * 单会话最多保留 {@value #MAX_MESSAGES} 条消息，避免长对话无限增长。
 */
@Component
public class ConversationStore {

    private static final Logger logger = LoggerFactory.getLogger(ConversationStore.class);
    private static final String NS = "conversations";
    private static final String DEFAULT_TITLE = "新对话";
    private static final int MAX_MESSAGES = 200;

    private final KeyValueStore store;
    private final ObjectMapper mapper;

    public ConversationStore(KeyValueStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public List<Conversation> list() {
        List<Conversation> all = new ArrayList<>();
        for (String raw : store.entries(NS).values()) {
            try {
                all.add(mapper.readValue(raw, Conversation.class));
            } catch (Exception e) {
                logger.warn("[会话] 解析会话失败，已跳过: {}", e.getMessage());
            }
        }
        all.sort(Comparator.comparingLong(Conversation::getUpdatedAt).reversed());
        return all;
    }

    public Optional<Conversation> get(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return store.get(NS, id).flatMap(this::parse);
    }

    public Conversation create(String title) {
        long now = System.currentTimeMillis();
        String safeTitle = (title == null || title.isBlank()) ? DEFAULT_TITLE : title.trim();
        Conversation c = new Conversation(newId(), safeTitle, now, now);
        save(c);
        return c;
    }

    public Conversation rename(String id, String title) {
        Conversation c = get(id).orElseThrow(() -> new IllegalArgumentException("会话不存在：" + id));
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        c.setTitle(title.trim().length() > 60 ? title.trim().substring(0, 60) : title.trim());
        return save(c);
    }

    public Conversation appendMessage(String id, ChatMessage message) {
        Conversation c = get(id).orElseThrow(() -> new IllegalArgumentException("会话不存在：" + id));
        c.getMessages().add(message);
        if (c.getMessages().size() > MAX_MESSAGES) {
            c.setMessages(new ArrayList<>(c.getMessages()
                    .subList(
                            c.getMessages().size() - MAX_MESSAGES,
                            c.getMessages().size())));
        }
        if ((c.getTitle() == null || c.getTitle().isBlank() || DEFAULT_TITLE.equals(c.getTitle()))
                && "user".equals(message.getRole())) {
            String t = message.getContent() == null
                    ? ""
                    : message.getContent().trim().replaceAll("\\s+", " ");
            if (!t.isBlank()) {
                c.setTitle(t.length() > 24 ? t.substring(0, 24) + "…" : t);
            }
        }
        return save(c);
    }

    public Conversation save(Conversation c) {
        c.setUpdatedAt(System.currentTimeMillis());
        try {
            store.put(NS, c.getId(), mapper.writeValueAsString(c));
        } catch (Exception e) {
            throw new IllegalStateException("保存会话失败", e);
        }
        return c;
    }

    public void delete(String id) {
        if (id != null && !id.isBlank()) {
            store.delete(NS, id);
        }
    }

    private Optional<Conversation> parse(String raw) {
        try {
            return Optional.of(mapper.readValue(raw, Conversation.class));
        } catch (Exception e) {
            logger.warn("[会话] 解析会话失败: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
