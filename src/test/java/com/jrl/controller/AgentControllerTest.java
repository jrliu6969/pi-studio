package com.jrl.controller;

import com.jrl.agent.AgentRequest;
import com.jrl.agent.AgentResponse;
import com.jrl.agent.AgentService;
import com.jrl.agent.ToolTrace;
import com.jrl.common.Result;
import com.jrl.common.StreamResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** AgentController 单元测试：入参校验、成功响应、流式映射。 */
class AgentControllerTest {

    @Mock private AgentService agentService;
    private AgentController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new AgentController(agentService);
    }

    @Test
    @DisplayName("chat 正常返回答案 + 轨迹")
    void chat() {
        AgentResponse resp = new AgentResponse("玫瑰", List.of(new ToolTrace("recognizeFlower", "p", "r", 5)));
        when(agentService.chat(anyString(), anyList())).thenReturn(resp);
        AgentRequest req = new AgentRequest();
        req.setQuestion("这是什么花");
        Result<AgentResponse> r = controller.chat(req);
        assertEquals(200, r.getCode());
        assertEquals("玫瑰", r.getData().answer());
        assertEquals(1, r.getData().toolCalls().size());
    }

    @Test
    @DisplayName("chat 空问题 -> 400")
    void chatEmpty() {
        AgentRequest req = new AgentRequest();
        req.setQuestion("  ");
        Result<AgentResponse> r = controller.chat(req);
        assertEquals(400, r.getCode());
        verifyNoInteractions(agentService);
    }

    @Test
    @DisplayName("chat null 请求体 -> 400")
    void chatNull() {
        assertEquals(400, controller.chat(null).getCode());
    }

    @Test
    @DisplayName("chatStream 把字符串片段映射为 StreamResponse")
    void chatStream() {
        when(agentService.chatStream(anyString(), anyList()))
                .thenReturn(Flux.just("你好", "，世界"));
        AgentRequest req = new AgentRequest();
        req.setQuestion("hi");
        Flux<StreamResponse> flux = controller.chatStream(req);
        List<StreamResponse> frames = flux.collectList().block();
        assertNotNull(frames);
        assertEquals(2, frames.size());
        assertEquals("你好", frames.get(0).getText());
        assertEquals("，世界", frames.get(1).getText());
    }

    @Test
    @DisplayName("status 返回启用状态")
    void status() {
        when(agentService.isEnabled()).thenReturn(true);
        Result<Map<String, Object>> r = controller.status();
        assertEquals(200, r.getCode());
        assertEquals(true, r.getData().get("enabled"));
    }
}
