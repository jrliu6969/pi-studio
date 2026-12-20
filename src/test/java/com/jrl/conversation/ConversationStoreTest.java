package com.jrl.conversation;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConversationStoreTest {

    private ConversationStore store;

    @BeforeEach
    void setUp() {
        store = new ConversationStore(new InMemoryKeyValueStore(), new ObjectMapper());
    }

    @Test
    @DisplayName("新建会话默认标题，首条用户消息自动生成标题")
    void createAndAutoTitle() {
        Conversation c = store.create(null);
        assertEquals("新对话", c.getTitle());
        assertNotNull(store.get(c.getId()));

        store.appendMessage(c.getId(), new ChatMessage("m1", "user", "月季叶子发黄怎么办", "advanced", List.of(), "t1", 1L));
        Conversation loaded = store.get(c.getId()).orElseThrow();
        assertEquals("月季叶子发黄怎么办", loaded.getTitle());
        assertEquals(1, loaded.getMessages().size());
    }

    @Test
    @DisplayName("会话列表按更新时间倒序，支持重命名与删除")
    void listRenameDelete() throws Exception {
        Conversation a = store.create("旧对话");
        Thread.sleep(5);
        Conversation b = store.create("新对话");
        List<Conversation> all = store.list();
        assertEquals(2, all.size());
        assertEquals(b.getId(), all.get(0).getId(), "最近更新的排前面");

        store.rename(a.getId(), "改个名字");
        assertEquals("改个名字", store.get(a.getId()).orElseThrow().getTitle());

        store.delete(a.getId());
        assertTrue(store.get(a.getId()).isEmpty());
        assertEquals(1, store.list().size());
    }

    @Test
    @DisplayName("向不存在的会话追加消息返回参数错误")
    void appendMissing() {
        assertThrows(
                IllegalArgumentException.class,
                () -> store.appendMessage("nope", new ChatMessage("m", "user", "hi", "basic", List.of(), null, 1L)));
    }
}
