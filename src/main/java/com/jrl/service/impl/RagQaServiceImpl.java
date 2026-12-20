package com.jrl.service.impl;

import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.service.RagQaService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

// 基于 QuestionAnswerAdvisor 实现的基础问答
@Service
public class RagQaServiceImpl implements RagQaService {

    private final ChatClient chatClient;
    private final ModelOptionsFactory optionsFactory;

    /** 应用侧额度统计；单测 new 构造时为 null，空值保护。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.observability.AiUsageMeter usageMeter;

    public RagQaServiceImpl(ChatClient.Builder builder, VectorStore vectorStore,
                            ModelOptionsFactory optionsFactory) {
        this.optionsFactory = optionsFactory;
        this.chatClient = builder
                .defaultSystem("你是一个知识库问答助手。请严格基于检索到的上下文回答，如果上下文中没有相关信息，直接说不知道。")
                .defaultAdvisors(
                        QuestionAnswerAdvisor.builder(vectorStore)
                                .searchRequest(SearchRequest.builder()
                                        .similarityThreshold(0.45) // 统一阈值
                                        .topK(5)
                                        .build())
                                .build()
                )
                .build();
    }

    @Override
    public String ask(String question) {
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        try {
            String answer = chatClient.prompt()
                    .user(question)
                    .options(optionsFactory.chatOptions(null, 0.5).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat("rag-qa", question, true);
            }
            return answer;
        } catch (RuntimeException e) {
            if (usageMeter != null) {
                usageMeter.recordChat("rag-qa", question, false);
            }
            throw e;
        }
    }



    @Override
    public String askWithTenant(String question, String organId) {
        String tenant = com.jrl.util.TenantValidator.validate(organId);
        if (usageMeter != null) {
            usageMeter.ensureAllowed();
        }
        try {
            String answer = chatClient.prompt()
                    .user(question)
                    .advisors(a -> a.param(
                            QuestionAnswerAdvisor.FILTER_EXPRESSION,
                            "organId == '" + tenant + "'"
                    ))
                    .options(optionsFactory.chatOptions(null, 0.5).mutate())
                    .call()
                    .content();
            if (usageMeter != null) {
                usageMeter.recordChat("rag-qa", question, true);
            }
            return answer;
        } catch (RuntimeException e) {
            if (usageMeter != null) {
                usageMeter.recordChat("rag-qa", question, false);
            }
            throw e;
        }
    }

}