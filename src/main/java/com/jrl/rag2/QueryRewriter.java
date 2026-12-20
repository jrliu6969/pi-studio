package com.jrl.rag2;

import com.jrl.config.model.ModelOptionsFactory;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * Query 改写：把 1 个问题拆成多个检索角度，提升召回覆盖面。
 *
 * <p>默认关闭（省额度）；开启时用便宜的聊天模型生成 3 条改写，解析编号行。
 * 任何失败都降级为「仅原问题」，绝不因改写失败阻断问答。</p>
 */
@Component
public class QueryRewriter {

    private static final Logger logger = LoggerFactory.getLogger(QueryRewriter.class);
    private static final String SYSTEM = "你是检索助手。把用户问题改写成3个不同的检索角度，每行一条，只输出3行，不要编号、不要解释。改写要覆盖问题的不同侧面。";

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;

    /** 应用侧额度统计；单测 new 构造时为 null，空值保护。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    public QueryRewriter(ChatClient.Builder builder, ModelOptionsFactory optionsFactory) {
        this.chatClient = builder.build();
        this.optionsFactory = optionsFactory;
    }

    /** 返回检索用的问题列表：第一条永远是原问题，后面是改写（可能为空）。 */
    public List<String> rewrite(String question, boolean enabled) {
        List<String> out = new ArrayList<>();
        out.add(question);
        if (!enabled || question == null || question.isBlank()) {
            return out;
        }
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        try {
            String raw = chatClient
                    .prompt()
                    .system(SYSTEM)
                    .user(question)
                    .options(optionsFactory.chatOptions(null, 0.3).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat("query-rewrite", question, true);
            }
            if (raw == null || raw.isBlank()) {
                return out;
            }
            for (String line : raw.split("\\r?\\n")) {
                String q = line.replaceAll("^\\s*\\d+[.、)]\\s*", "")
                        .replaceAll("^[-*]\\s*", "")
                        .trim();
                if (!q.isEmpty() && q.length() <= 120 && !q.equals(question)) {
                    out.add(q);
                }
                if (out.size() >= 4) {
                    break;
                }
            }
            logger.info("[RAG2] Query 改写 {} -> {} 条", question, out.size());
        } catch (Exception e) {
            if (usageMeter != null) {
                usageMeter.recordChat("query-rewrite", question, false);
            }
            logger.warn("[RAG2] Query 改写失败，使用原问题: {}", e.getMessage());
        }
        return out;
    }
}
