package com.jrl.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.AnswerResponse;
import com.jrl.common.Rag2Response;
import com.jrl.common.StreamResponse;
import com.jrl.conversation.ChatAnswer;
import com.jrl.conversation.ChatRequest;
import com.jrl.conversation.ChatStreamEvent;
import com.jrl.conversation.Conversation;
import com.jrl.conversation.ConversationStore;
import com.jrl.deepthink.DeepThinkService;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.DirectChatService;
import com.jrl.service.Rag2Service;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import reactor.core.publisher.Flux;

/** 统一问答服务测试：会话落库、模式路由、多轮历史、流式事件。 */
class ChatServiceImplTest {

    @Mock
    private DirectChatService directChatService;

    @Mock
    private AdvancedRagService advancedRagService;

    @Mock
    private Rag2Service rag2Service;

    @Mock
    private DeepThinkService deepThinkService;

    private ConversationStore conversationStore;
    private ChatServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        conversationStore = new ConversationStore(new InMemoryKeyValueStore(), new ObjectMapper());
        service = new ChatServiceImpl(
                directChatService, advancedRagService, rag2Service, conversationStore, deepThinkService);
    }

    private ChatRequest req(String question, String mode) {
        ChatRequest r = new ChatRequest();
        r.setQuestion(question);
        r.setMode(mode);
        return r;
    }

    @Test
    @DisplayName("高级模式：答案与引用入会话，第二轮自动携带上一轮历史")
    void advancedSyncAndHistory() {
        when(advancedRagService.askWithOrgan(anyString(), any(), anyList(), any()))
                .thenReturn(new AnswerResponse("每月浇水两次", List.of(Map.of("filename", "养护.pdf"))));

        ChatAnswer first = service.ask(req("月季怎么浇水", "advanced"));
        assertNotNull(first.getSessionId());
        assertEquals("每月浇水两次", first.getAnswer());
        assertEquals(1, first.getReferences().size());
        assertNotNull(first.getMessageId());

        Conversation saved = conversationStore.get(first.getSessionId()).orElseThrow();
        assertEquals(2, saved.getMessages().size());
        assertEquals("user", saved.getMessages().get(0).getRole());
        assertEquals("assistant", saved.getMessages().get(1).getRole());

        ChatRequest secondReq = req("那冬天呢", "advanced");
        secondReq.setSessionId(first.getSessionId());
        service.ask(secondReq);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, String>>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(advancedRagService, times(2)).askWithOrgan(anyString(), any(), historyCaptor.capture(), any());
        List<Map<String, String>> history = historyCaptor.getAllValues().get(1);
        assertEquals(2, history.size(), "第二轮应带上第一轮 user/assistant 两条历史");
        assertEquals("月季怎么浇水", history.get(0).get("content"));
        assertEquals("每月浇水两次", history.get(1).get("content"));
    }

    @Test
    @DisplayName("基础模式路由到 DirectChatService，引用为空")
    void basicMode() {
        when(directChatService.chat(eq("你好"), anyList())).thenReturn("你好，有什么可以帮你？");
        ChatAnswer answer = service.ask(req("你好", "basic"));
        assertEquals("你好，有什么可以帮你？", answer.getAnswer());
        assertTrue(answer.getReferences().isEmpty());
        verify(directChatService).chat(eq("你好"), anyList());
        verifyNoInteractions(advancedRagService);
    }

    @Test
    @DisplayName("RAG2 模式路由并向会话写入引用")
    void rag2Mode() {
        Rag2Response resp = new Rag2Response();
        resp.setAnswer("RAG2 答案");
        resp.setReferences(List.of(Map.of("filename", "a.txt", "relevance", 0.9)));
        when(rag2Service.ask(eq("问题"), any(), anyList(), any())).thenReturn(resp);

        ChatAnswer answer = service.ask(req("问题", "rag2"));
        assertEquals("RAG2 答案", answer.getAnswer());
        assertEquals(1, answer.getReferences().size());
        verify(rag2Service).ask(eq("问题"), any(), anyList(), any());
    }

    @Test
    @DisplayName("高级流式：输出 meta/references/delta/done 事件并落库完整答案")
    void streamAdvanced() {
        List<Map<String, Object>> refs = List.of(Map.of("filename", "book.pdf"));
        when(advancedRagService.askWithOrganStream(anyString(), any(), anyList(), any()))
                .thenReturn(Flux.just(new StreamResponse(refs), new StreamResponse("你好"), new StreamResponse("，世界")));

        List<ChatStreamEvent> events =
                service.stream(req("打个招呼", "advanced")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        assertTrue(events.stream().anyMatch(e -> "references".equals(e.getType())));
        String text = events.stream()
                .filter(e -> "delta".equals(e.getType()))
                .map(ChatStreamEvent::getText)
                .reduce("", String::concat);
        assertEquals("你好，世界", text);
        ChatStreamEvent done = events.get(events.size() - 1);
        assertEquals("done", done.getType());
        assertNotNull(done.getMessageId());

        String sessionId = events.get(0).getSessionId();
        Conversation saved = conversationStore.get(sessionId).orElseThrow();
        assertEquals("你好，世界", saved.getMessages().get(1).getContent());
        assertEquals(1, saved.getMessages().get(1).getReferences().size());
    }

    @Test
    @DisplayName("基础流式：逐段 delta 与 done，并保存会话")
    void streamBasic() {
        when(directChatService.stream(eq("在吗"), anyList())).thenReturn(Flux.just("在", "的"));
        List<ChatStreamEvent> events =
                service.stream(req("在吗", "basic")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        String text = events.stream()
                .filter(e -> "delta".equals(e.getType()))
                .map(ChatStreamEvent::getText)
                .reduce("", String::concat);
        assertEquals("在的", text);
        assertEquals("done", events.get(events.size() - 1).getType());
        Conversation saved = conversationStore.get(events.get(0).getSessionId()).orElseThrow();
        assertEquals("在的", saved.getMessages().get(1).getContent());
    }

    @Test
    @DisplayName("流式错误帧：服务层包装的“生成回答时发生错误”转为 error 事件，不保存为答案")
    void streamErrorFrameBecomesErrorEvent() {
        when(advancedRagService.askWithOrganStream(anyString(), any(), anyList(), anyList()))
                .thenReturn(Flux.just(new StreamResponse("生成回答时发生错误：Connection reset")));
        List<ChatStreamEvent> events =
                service.stream(req("会失败", "advanced")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        ChatStreamEvent last = events.get(events.size() - 1);
        assertEquals("error", last.getType());
        assertEquals("Connection reset", last.getError());
        assertFalse(events.stream().anyMatch(e -> "done".equals(e.getType())));
        assertFalse(events.stream().anyMatch(e -> "delta".equals(e.getType())));
        Conversation saved = conversationStore.get(events.get(0).getSessionId()).orElseThrow();
        assertEquals(1, saved.getMessages().size(), "错误帧不应写入助手答案");
    }

    @Test
    @DisplayName("RAG2 流式：检索错误帧转为 error 事件")
    void streamRag2ErrorFrameBecomesErrorEvent() {
        when(rag2Service.askStream(anyString(), any(), anyList(), anyList()))
                .thenReturn(Flux.just(new StreamResponse("检索资料时发生错误：向量库不可用")));
        List<ChatStreamEvent> events =
                service.stream(req("问题", "rag2")).collectList().block();
        assertNotNull(events);
        assertEquals("error", events.get(events.size() - 1).getType());
        assertEquals("向量库不可用", events.get(events.size() - 1).getError());
        assertFalse(events.stream().anyMatch(e -> "done".equals(e.getType())));
    }

    @Test
    @DisplayName("RAG2 流式：references 帧 + 逐段 delta + done，并保存会话")
    void streamRag2() {
        List<Map<String, Object>> refs = List.of(Map.of("filename", "a.txt"));
        when(rag2Service.askStream(anyString(), any(), anyList(), anyList()))
                .thenReturn(Flux.just(new StreamResponse(refs), new StreamResponse("RAG2"), new StreamResponse("流式")));
        List<ChatStreamEvent> events =
                service.stream(req("问题", "rag2")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        assertTrue(events.stream().anyMatch(e -> "references".equals(e.getType())));
        String text = events.stream()
                .filter(e -> "delta".equals(e.getType()))
                .map(ChatStreamEvent::getText)
                .reduce("", String::concat);
        assertEquals("RAG2流式", text);
        assertEquals("done", events.get(events.size() - 1).getType());
        Conversation saved = conversationStore.get(events.get(0).getSessionId()).orElseThrow();
        assertEquals("RAG2流式", saved.getMessages().get(1).getContent());
    }

    @Test
    @DisplayName("深度思考模式：透传 step 事件并保存最终答案与引用")
    void streamDeep() {
        List<Map<String, Object>> refs = List.of(Map.of("filename", "guide.pdf"));
        when(deepThinkService.think(eq("复杂问题"), any(), anyList(), anyList()))
                .thenReturn(Flux.just(
                        ChatStreamEvent.step("plan", "拆解问题", "running", null),
                        ChatStreamEvent.step("plan", "拆解问题", "done", "拆成 2 个角度"),
                        ChatStreamEvent.references(null, refs),
                        ChatStreamEvent.delta(null, "最终答案")));

        List<ChatStreamEvent> events =
                service.stream(req("复杂问题", "deep")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        assertTrue(events.stream().anyMatch(e -> "step".equals(e.getType())));
        assertTrue(events.stream().anyMatch(e -> "references".equals(e.getType())));
        assertEquals(
                "最终答案",
                events.stream()
                        .filter(e -> "delta".equals(e.getType()))
                        .map(ChatStreamEvent::getText)
                        .reduce("", String::concat));
        assertEquals("done", events.get(events.size() - 1).getType());

        Conversation saved = conversationStore.get(events.get(0).getSessionId()).orElseThrow();
        assertEquals("最终答案", saved.getMessages().get(1).getContent());
        assertEquals(1, saved.getMessages().get(1).getReferences().size());
    }

    @Test
    @DisplayName("深度思考模式：error 事件不写入助手消息")
    void streamDeepError() {
        when(deepThinkService.think(anyString(), any(), anyList(), anyList()))
                .thenReturn(Flux.just(ChatStreamEvent.error(null, "模型超时")));
        List<ChatStreamEvent> events =
                service.stream(req("复杂问题", "deep")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        assertEquals("error", events.get(events.size() - 1).getType());
        Conversation saved = conversationStore.get(events.get(0).getSessionId()).orElseThrow();
        assertEquals(1, saved.getMessages().size(), "失败时不应写入助手消息");
    }

    @Test
    @DisplayName("深度思考多轮追问：第二轮把上一轮会话历史传给 DeepThinkService")
    void deepModeCarriesHistory() {
        when(deepThinkService.think(anyString(), any(), anyList(), anyList()))
                .thenReturn(Flux.just(ChatStreamEvent.delta(null, "答案")));
        ChatAnswer first = service.ask(req("月季怎么浇水", "deep"));
        ChatRequest followUp = req("那冬天呢", "deep");
        followUp.setSessionId(first.getSessionId());
        service.ask(followUp);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, String>>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(deepThinkService, times(2)).think(anyString(), any(), anyList(), historyCaptor.capture());
        List<Map<String, String>> secondHistory = historyCaptor.getAllValues().get(1);
        assertEquals(2, secondHistory.size(), "追问应携带上一轮 user/assistant 历史");
        assertEquals("月季怎么浇水", secondHistory.get(0).get("content"));
        assertEquals("答案", secondHistory.get(1).get("content"));
    }

    @Test
    @DisplayName("问答请求的资料分类会透传给检索服务")
    void categoriesPassedThrough() {
        when(advancedRagService.askWithOrgan(anyString(), any(), anyList(), anyList()))
                .thenReturn(new AnswerResponse("答案", List.of()));
        ChatRequest request = req("月季怎么养", "advanced");
        request.setCategories(List.of("养护手册", "制度"));
        service.ask(request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> catsCaptor = ArgumentCaptor.forClass(List.class);
        verify(advancedRagService).askWithOrgan(anyString(), any(), anyList(), catsCaptor.capture());
        assertEquals(List.of("养护手册", "制度"), catsCaptor.getValue());
    }

    @Test
    @DisplayName("空问题、非法模式、不存在的会话返回参数错误")
    void validation() {
        assertThrows(IllegalArgumentException.class, () -> service.ask(req("  ", "basic")));
        assertThrows(IllegalArgumentException.class, () -> service.ask(req("hi", "unknown")));
        ChatRequest badSession = req("hi", "basic");
        badSession.setSessionId("not-exist");
        assertThrows(IllegalArgumentException.class, () -> service.ask(badSession));
    }

    @Test
    @DisplayName("流式异常转为 error 事件，不向调用方抛错")
    void streamErrorEvent() {
        when(directChatService.stream(anyString(), anyList())).thenReturn(Flux.error(new RuntimeException("模型挂了")));
        List<ChatStreamEvent> events =
                service.stream(req("会失败", "basic")).collectList().block();
        assertNotNull(events);
        assertEquals("meta", events.get(0).getType());
        assertEquals("error", events.get(events.size() - 1).getType());
        assertTrue(events.get(events.size() - 1).getError().contains("模型挂了"));
        assertNotNull(conversationStore.get(events.get(0).getSessionId()).orElseThrow(), "用户问题仍应保留在会话中");
    }
}
