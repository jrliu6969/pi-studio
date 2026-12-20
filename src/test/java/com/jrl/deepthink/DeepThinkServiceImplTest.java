package com.jrl.deepthink;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import com.jrl.conversation.ChatStreamEvent;
import com.jrl.rag2.HybridRetriever;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.test.util.ReflectionTestUtils;

/** 深度思考流程测试：拆解/检索/撰写/自检事件与降级。 */
class DeepThinkServiceImplTest {

    @Mock
    private ChatClient.Builder builder;

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec reqSpec;

    @Mock
    private ChatClient.CallResponseSpec callSpec;

    @Mock
    private HybridRetriever retriever;

    private ExecutorService executor;
    private DeepThinkServiceImpl service;

    private static final String PLAN_JSON = "{\"steps\":[\"月季叶子发黄有哪些常见原因\",\"如何判断是缺肥还是烂根\"]}";
    private static final String DRAFT_ANSWER = "初稿：可能是浇水过多或缺肥，需要结合土壤判断。";
    private static final String VERIFY_JSON = "{\"issues\":[\"补充资料依据\"],\"answer\":\"修正后的最终答案：先检查土壤湿度，再判断是否缺肥。【1】\"}";

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(reqSpec);
        when(reqSpec.system(anyString())).thenReturn(reqSpec);
        when(reqSpec.user(anyString())).thenReturn(reqSpec);
        when(reqSpec.options(any())).thenReturn(reqSpec);
        when(reqSpec.call()).thenReturn(callSpec);

        Document doc = Document.builder()
                .id("d1")
                .text("月季喜阳光，浇水过多容易烂根发黄。")
                .metadata(Map.of("filename", "garden.pdf", "page", 2))
                .build();
        when(retriever.retrieve(anyString(), anyString(), anyList()))
                .thenReturn(List.of(new HybridRetriever.Hit(doc, 0.75, "vector")));

        ModelRouterProperties props = new ModelRouterProperties();
        executor = Executors.newSingleThreadExecutor();
        service = new DeepThinkServiceImpl(builder, new ModelOptionsFactory(props), retriever, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    @DisplayName("完整流程：输出计划/检索/初稿/自检事件，并使用自检修正后的答案")
    void fullFlow() {
        when(callSpec.content()).thenReturn(PLAN_JSON, DRAFT_ANSWER, VERIFY_JSON);

        List<ChatStreamEvent> events =
                service.think("月季叶子发黄怎么办", "o1").collectList().block();
        assertNotNull(events);

        List<String> types = events.stream().map(ChatStreamEvent::getType).toList();
        assertTrue(types.contains("step"));
        assertTrue(types.contains("references"));
        assertTrue(types.contains("delta"));
        assertFalse(types.contains("error"), "正常流程不应出现 error 事件");

        List<String> stepKeys = events.stream()
                .filter(e -> "step".equals(e.getType()))
                .map(ChatStreamEvent::getStep)
                .distinct()
                .toList();
        assertEquals(List.of("plan", "retrieve", "draft", "verify"), stepKeys);
        assertTrue(events.stream()
                .anyMatch(e ->
                        "step".equals(e.getType()) && "verify".equals(e.getStep()) && "done".equals(e.getStatus())));

        ChatStreamEvent refs = events.stream()
                .filter(e -> "references".equals(e.getType()))
                .findFirst()
                .orElseThrow();
        assertEquals(1, refs.getReferences().size());
        assertEquals("garden.pdf", refs.getReferences().get(0).get("filename"));

        ChatStreamEvent delta = events.get(events.size() - 1);
        assertEquals("delta", delta.getType());
        assertTrue(delta.getText().startsWith("修正后的最终答案"));
        assertTrue(delta.getText().contains("【1】"));
        verify(retriever, atLeastOnce()).retrieve(anyString(), eq("o1"), anyList());
    }

    @Test
    @DisplayName("多轮追问：历史对话会进入规划与初稿提示词，追问不再丢失上下文")
    void historyIsIncludedInPrompts() {
        String verifyNoIssues = "{\"issues\":[],\"answer\":\"\"}";
        when(callSpec.content()).thenReturn(PLAN_JSON, DRAFT_ANSWER, verifyNoIssues);
        List<Map<String, String>> history = List.of(
                Map.of("role", "user", "content", "月季怎么浇水"), Map.of("role", "assistant", "content", "生长期每 2-3 天浇一次"));

        List<ChatStreamEvent> events =
                service.think("那冬天呢", "o1", List.of(), history).collectList().block();
        assertNotNull(events);
        assertFalse(events.stream().anyMatch(e -> "error".equals(e.getType())));

        org.mockito.ArgumentCaptor<String> userCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(reqSpec, atLeast(3)).user(userCaptor.capture());
        List<String> prompts = userCaptor.getAllValues();
        assertTrue(prompts.get(0).contains("最近对话") && prompts.get(0).contains("月季怎么浇水"), "规划阶段应看到历史问题");
        assertTrue(prompts.get(1).contains("最近对话") && prompts.get(1).contains("生长期每 2-3 天浇一次"), "初稿阶段应看到历史回答");
        assertTrue(prompts.get(1).contains("那冬天呢"), "初稿阶段仍应包含当前问题");
    }

    @Test
    @DisplayName("模型不按 JSON 输出时降级：计划回退原问题，自检不修改初稿")
    void fallbackWhenNotJson() {
        when(callSpec.content()).thenReturn("不是 JSON 的计划", "这是初稿答案", "不是 JSON 的检查");
        when(retriever.retrieve(anyString(), anyString(), anyList())).thenReturn(List.of());

        List<ChatStreamEvent> events =
                service.think("一个复杂问题", "o1").collectList().block();
        assertNotNull(events);
        assertFalse(events.stream().anyMatch(e -> "error".equals(e.getType())));
        ChatStreamEvent delta = events.get(events.size() - 1);
        assertEquals("delta", delta.getType());
        assertEquals("这是初稿答案", delta.getText());
        assertTrue(events.stream().noneMatch(e -> "references".equals(e.getType())), "没有检索到资料时不发 references 事件");
    }

    @Test
    @DisplayName("自我检查发现问题且未给修正版时：补充查证并修订答案")
    void revisionRoundWhenIssuesWithoutAnswer() {
        String verifyIssuesOnly = "{\"issues\":[\"缺少浇水频率依据\"],\"answer\":\"\"}";
        when(callSpec.content()).thenReturn(PLAN_JSON, DRAFT_ANSWER, verifyIssuesOnly, "修订后的完整答案：先看土壤湿度再浇水。【1】");

        List<ChatStreamEvent> events =
                service.think("月季叶子发黄怎么办", "o1").collectList().block();
        assertNotNull(events);
        assertFalse(events.stream().anyMatch(e -> "error".equals(e.getType())), "不应出现 error 事件");
        assertTrue(
                events.stream()
                        .anyMatch(e -> "step".equals(e.getType())
                                && "revise".equals(e.getStep())
                                && "done".equals(e.getStatus())),
                "应出现补充查证与修订步骤");
        ChatStreamEvent delta = events.get(events.size() - 1);
        assertEquals("delta", delta.getType());
        assertTrue(delta.getText().startsWith("修订后的完整答案"));
    }

    @Test
    @DisplayName("代码工具开启时：计划含 python 会执行并输出 code 步骤")
    void codeToolStep() {
        CodeExecutionService codeService = mock(CodeExecutionService.class);
        when(codeService.isEnabled()).thenReturn(true);
        when(codeService.execute(anyString())).thenReturn(new CodeExecutionService.CodeResult(true, "42", "", 5));
        ReflectionTestUtils.setField(service, "codeExecutionService", codeService);

        String planWithPython = "{\"steps\":[\"计算 6 乘以 7\"],\"python\":\"print(6*7)\"}";
        String verifyNoIssues = "{\"issues\":[],\"answer\":\"\"}";
        when(callSpec.content()).thenReturn(planWithPython, "答案是 42", verifyNoIssues);

        List<ChatStreamEvent> events =
                service.think("6 乘以 7 等于多少", "o1").collectList().block();
        assertNotNull(events);
        assertTrue(events.stream()
                .anyMatch(e -> "step".equals(e.getType())
                        && "code".equals(e.getStep())
                        && "done".equals(e.getStatus())
                        && e.getDetail() != null
                        && e.getDetail().contains("42")));
        verify(codeService).execute("print(6*7)");
        ChatStreamEvent delta = events.get(events.size() - 1);
        assertEquals("delta", delta.getType());
        assertEquals("答案是 42", delta.getText());
    }

    @Test
    @DisplayName("命令工具开启时：计划含 shell 会执行并输出 shell 步骤")
    void shellToolStep() {
        ShellCommandService shellService = mock(ShellCommandService.class);
        when(shellService.isEnabled()).thenReturn(true);
        when(shellService.execute(anyString()))
                .thenReturn(new ShellCommandService.CommandResult(true, "java 25", "", "java -version", 8));
        ReflectionTestUtils.setField(service, "shellCommandService", shellService);

        String planWithShell = "{\"steps\":[\"查看 Java 版本\"],\"shell\":\"java -version\"}";
        String verifyNoIssues = "{\"issues\":[],\"answer\":\"\"}";
        when(callSpec.content()).thenReturn(planWithShell, "版本是 25", verifyNoIssues);

        List<ChatStreamEvent> events =
                service.think("当前 Java 版本", "o1").collectList().block();
        assertNotNull(events);
        assertTrue(
                events.stream()
                        .anyMatch(e -> "step".equals(e.getType())
                                && "shell".equals(e.getStep())
                                && "done".equals(e.getStatus())
                                && e.getDetail() != null
                                && e.getDetail().contains("java 25")),
                "应输出 shell 执行步骤并带出结果");
        verify(shellService).execute("java -version");
        ChatStreamEvent delta = events.get(events.size() - 1);
        assertEquals("delta", delta.getType());
        assertEquals("版本是 25", delta.getText());
    }

    @Test
    @DisplayName("命令工具关闭时：计划含 shell 也只输出提示，不执行")
    void shellToolDisabledNotice() {
        ShellCommandService shellService = mock(ShellCommandService.class);
        when(shellService.isEnabled()).thenReturn(false);
        ReflectionTestUtils.setField(service, "shellCommandService", shellService);

        String planWithShell = "{\"steps\":[\"查看版本\"],\"shell\":\"java -version\"}";
        when(callSpec.content()).thenReturn(planWithShell, "答案", "{\"issues\":[],\"answer\":\"\"}");

        List<ChatStreamEvent> events = service.think("版本", "o1").collectList().block();
        assertNotNull(events);
        assertTrue(events.stream()
                .anyMatch(e -> "step".equals(e.getType())
                        && "shell".equals(e.getStep())
                        && e.getDetail() != null
                        && e.getDetail().contains("未启用")));
        verify(shellService, never()).execute(anyString());
    }

    @Test
    @DisplayName("模型调用失败时输出 error 事件而不是抛出异常")
    void errorEvent() {
        when(callSpec.content()).thenThrow(new RuntimeException("模型挂了"));
        List<ChatStreamEvent> events =
                service.think("会失败的问题", "o1").collectList().block();
        assertNotNull(events);
        ChatStreamEvent last = events.get(events.size() - 1);
        assertEquals("error", last.getType());
        assertTrue(last.getError().contains("模型挂了"));
    }
}
