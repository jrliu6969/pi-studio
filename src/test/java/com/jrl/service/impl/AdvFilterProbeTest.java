package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.alibaba.cloud.ai.advisor.RetrievalRerankAdvisor;
import com.alibaba.cloud.ai.model.RerankModel;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

/** 验证高级 RAG 的 RetrievalRerankAdvisor 能收到并通过上下文过滤表达式。 */
class AdvFilterProbeTest {

    @Test
    @DisplayName("分类过滤表达式使用 IN 语法且不含括号分组（避免 Qdrant 转换器丢弃 Group）")
    void filterExpressionUsesInWithoutGroup() {
        String expr = AdvancedRagServiceImpl.buildFilterExpression("o1", List.of("报名须知", "备考资料"));
        assertEquals("organId == 'o1' && category in ['报名须知','备考资料']", expr);
        org.springframework.ai.vectorstore.filter.Filter.Expression parsed =
                new org.springframework.ai.vectorstore.filter.FilterExpressionTextParser().parse(expr);
        assertFalse(parsed.toString().contains("Group"), "过滤表达式不应产生 Group 操作数: " + parsed);
    }

    @Test
    @DisplayName("advisors(a -> a.param(qa_filter_expression, ...)) 应作用于向量检索")
    void filterExpressionReachesAdvisor() {
        VectorStore vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        RerankModel rerankModel = mock(RerankModel.class);
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions())
                .thenReturn(
                        org.springframework.ai.chat.prompt.ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ok")))));

        ChatClient client = ChatClient.builder(chatModel)
                .defaultAdvisors(new RetrievalRerankAdvisor(
                        vectorStore,
                        rerankModel,
                        SearchRequest.builder()
                                .topK(15)
                                .similarityThreshold(0.45)
                                .build()))
                .build();
        client.prompt()
                .messages(List.of(new UserMessage("月季怎么养")))
                .advisors(a -> a.param("qa_filter_expression", "organId == 'o1' && (category == '报名须知')"))
                .call()
                .content();

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        assertNotNull(captor.getValue().getFilterExpression(), "过滤表达式未传到向量检索");
        String expr = captor.getValue().getFilterExpression().toString();
        assertTrue(expr.contains("organId") && expr.contains("category"), expr);
    }
}
