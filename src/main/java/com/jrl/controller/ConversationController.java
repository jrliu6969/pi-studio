package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.conversation.ChatMessage;
import com.jrl.conversation.Conversation;
import com.jrl.conversation.ConversationStore;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 会话管理：列表、详情、重命名、删除。 */
@RestController
@RequestMapping("/conversations")
public class ConversationController {

    private final ConversationStore conversationStore;

    public ConversationController(ConversationStore conversationStore) {
        this.conversationStore = conversationStore;
    }

    @GetMapping
    public Result<List<Map<String, Object>>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Conversation c : conversationStore.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("title", c.getTitle());
            m.put("createdAt", c.getCreatedAt());
            m.put("updatedAt", c.getUpdatedAt());
            List<ChatMessage> msgs = c.getMessages();
            m.put("messageCount", msgs == null ? 0 : msgs.size());
            if (msgs != null && !msgs.isEmpty()) {
                String last = msgs.get(msgs.size() - 1).getContent();
                m.put("lastMessage", last == null ? "" : (last.length() > 60 ? last.substring(0, 60) + "…" : last));
            }
            out.add(m);
        }
        return Result.success(out);
    }

    @PostMapping
    public Result<Conversation> create(@RequestBody(required = false) Map<String, String> body) {
        String title = body == null ? null : body.get("title");
        return Result.success(conversationStore.create(title));
    }

    @GetMapping("/{id}")
    public Result<Conversation> get(@PathVariable String id) {
        return conversationStore.get(id)
                .map(Result::success)
                .orElseGet(() -> Result.notFound("会话不存在"));
    }

    @PostMapping("/{id}/title")
    public Result<Conversation> rename(@PathVariable String id, @RequestBody(required = false) Map<String, String> body) {
        String title = body == null ? null : body.get("title");
        return Result.success(conversationStore.rename(id, title));
    }

    @DeleteMapping("/{id}")
    public Result<String> delete(@PathVariable String id) {
        conversationStore.delete(id);
        return Result.success("会话已删除");
    }
}