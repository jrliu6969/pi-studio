package com.jrl.deepthink;

import com.jrl.conversation.ChatStreamEvent;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

/**
 * 深度思考（任务流基础版）：不执行任何系统命令，通过「拆解问题 → 检索资料 → 撰写初稿 → 自我检查」
 * 多步循环产出更可靠的答案，并逐步输出思考事件供前端可视化。
 */
public interface DeepThinkService {

    /** 输出 step / references / delta / error 事件（不含会话 meta 与落库）。 */
    default Flux<ChatStreamEvent> think(String question, String organId) {
        return think(question, organId, List.of(), List.of());
    }

    /** 带资料分类过滤的深度思考：categories 为空表示不限分类。 */
    default Flux<ChatStreamEvent> think(String question, String organId, List<String> categories) {
        return think(question, organId, categories, List.of());
    }

    /** 带资料分类过滤与多轮会话历史的深度思考：history 格式同统一问答的 user/assistant 轮次。 */
    Flux<ChatStreamEvent> think(String question, String organId, List<String> categories,
                                List<Map<String, String>> history);
}