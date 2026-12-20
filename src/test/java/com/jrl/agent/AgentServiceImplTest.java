package com.jrl.agent;

import com.jrl.common.AiCallException;
import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.prompt.ChatOptions;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** AgentServiceImpl 单元测试：mock 整条 ChatClient 链，验证编排/轨迹/降级/开关。 */
class AgentServiceImplTest {

    @Mock private ChatClient.Builder builder;
    @Mock private ChatClient chatClient;
    @Mock private ChatClient.ChatClientRequestSpec requestSpec;
    @Mock private ChatClient.CallResponseSpec callSpec;
    @Mock private AgentTools agentTools;

    private ToolTraceContext traceContext;
    private AgentProperties properties;
    private AgentServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        traceContext = new ToolTraceContext();
        properties = new AgentProperties();

        when(builder.defaultSystem(anyString())).thenReturn(builder);
        when(builder.defaultTools(any())).thenReturn(builder);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.messages(any(List.class))).thenReturn(requestSpec);
        when(requestSpec.options(any(ChatOptions.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenAnswer(inv -> {
            // 模拟模型内部调用了工具：记录一条轨迹
            traceContext.record("recognizeFlower", "path=D:/a.jpg", "这是玫瑰", 12);
            return "识别结果是玫瑰。";
        });

        ModelRouterProperties routerProps = new ModelRouterProperties();
        service = new AgentServiceImpl(builder, agentTools, traceContext,
                new ModelOptionsFactory(routerProps), properties);
    }

    @Test
    @DisplayName("chat 返回答案 + 工具轨迹")
    void chatWithTraces() {
        AgentResponse r = service.chat("这是什么花？", List.of());
        assertEquals("识别结果是玫瑰。", r.answer());
        assertEquals(1, r.toolCalls().size());
        assertEquals("recognizeFlower", r.toolCalls().get(0).tool());
        assertTrue(r.timestamp() > 0);
    }

    @Test
    @DisplayName("模型返回空内容 -> 兜底提示")
    void emptyAnswer() {
        when(callSpec.content()).thenReturn("   ");
        AgentResponse r = service.chat("hi", List.of());
        assertTrue(r.answer().contains("无法回答"));
        assertTrue(r.toolCalls().isEmpty());
    }

    @Test
    @DisplayName("底层异常 -> 502 友好提示，且轨迹被清理")
    void exceptionDegrades() {
        when(callSpec.content()).thenThrow(new RuntimeException("HTTP 500 crash"));
        AiCallException ex = assertThrows(AiCallException.class, () -> service.chat("hi", List.of()));
        assertEquals(502, ex.getCode());
        assertTrue(ex.getMessage().contains("智能助手暂时不可用"));
        // 异常路径也应清理 ThreadLocal
        traceContext.begin();
        assertTrue(traceContext.end().isEmpty());
    }

    @Test
    @DisplayName("enabled=false -> 503 明确提示")
    void disabled() {
        properties.setEnabled(false);
        AiCallException ex = assertThrows(AiCallException.class, () -> service.chat("hi", List.of()));
        assertEquals(503, ex.getCode());
        assertTrue(ex.getMessage().contains("app.agent.enabled"));
    }

    @Test
    @DisplayName("多轮历史被正确传入并构造消息")
    void historyPassed() {
        List<Map<String, String>> history = List.of(
                Map.of("role", "user", "content", "上一问"),
                Map.of("role", "assistant", "content", "上一答"));
        service.chat("新问题", history);
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Message>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(requestSpec).messages(captor.capture());
        List<Message> messages = captor.getValue();
        // 2 条历史 + 1 条当前问题
        assertEquals(3, messages.size());
        assertEquals("新问题", ((org.springframework.ai.chat.messages.UserMessage) messages.get(2)).getText());
    }

    @Test
    @DisplayName("超长历史被截断到 maxHistoryTurns")
    void historyTruncated() {
        properties.setMaxHistoryTurns(1); // 最多保留 1 轮 = 2 条历史消息
        java.util.List<Map<String, String>> history = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            history.add(Map.of("role", "user", "content", "q" + i));
            history.add(Map.of("role", "assistant", "content", "a" + i));
        }
        service.chat("now", history);
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Message>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(requestSpec).messages(captor.capture());
        // 2 条历史 + 1 条当前 = 3
        assertEquals(3, captor.getValue().size());
    }

    @Test
    @DisplayName("isEnabled 跟随配置")
    void isEnabled() {
        assertTrue(service.isEnabled());
        properties.setEnabled(false);
        assertFalse(service.isEnabled());
    }
}
