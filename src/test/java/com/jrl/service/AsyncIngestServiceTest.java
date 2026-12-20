package com.jrl.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockMultipartFile;

/** 异步入库任务测试：提交后异步执行并可通过 jobId 查询状态。 */
class AsyncIngestServiceTest {

    @Mock
    private AdvancedRagService advancedRagService;

    @Mock
    private Rag2Service rag2Service;

    private ExecutorService executor;
    private AsyncIngestService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        executor = Executors.newSingleThreadExecutor();
        service = new AsyncIngestService(advancedRagService, rag2Service, executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "doc.txt", "text/plain", "hello".getBytes());
    }

    private void await(String jobId) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            AsyncIngestService.Job job = service.get(jobId);
            if (job != null && !"QUEUED".equals(job.getStatus()) && !"RUNNING".equals(job.getStatus())) {
                return;
            }
            Thread.sleep(10);
        }
        fail("任务未在预期时间内完成");
    }

    @Test
    @DisplayName("advanced 模式提交后异步执行并返回 SUCCESS")
    void advancedSuccess() throws Exception {
        when(advancedRagService.ingestDocument(any(), eq("o1"), any())).thenReturn(4);

        AsyncIngestService.Job job = service.submit(file(), "o1", "advanced");
        assertNotNull(job.getJobId());
        await(job.getJobId());

        AsyncIngestService.Job done = service.get(job.getJobId());
        assertEquals("SUCCESS", done.getStatus());
        assertEquals(4, done.getResultCount());
        verify(advancedRagService).ingestDocument(any(), eq("o1"), any());
    }

    @Test
    @DisplayName("rag2 模式失败时记录 FAILED 与错误信息")
    void rag2Failure() throws Exception {
        when(rag2Service.ingest(any(), eq("o2"), any())).thenThrow(new IllegalArgumentException("文档解析失败"));

        AsyncIngestService.Job job = service.submit(file(), "o2", "rag2");
        await(job.getJobId());

        AsyncIngestService.Job done = service.get(job.getJobId());
        assertEquals("FAILED", done.getStatus());
        assertTrue(done.getError().contains("文档解析失败"));
    }

    @Test
    @DisplayName("缺模型 Key 导致入库失败时给出统一中文提示")
    void missingKeyFailureUsesUnifiedHint() throws Exception {
        when(rag2Service.ingest(any(), eq("o3"), any()))
                .thenThrow(new IllegalStateException("当前供应商 dashscope 的聊天模型未装配（Bean: dashscopeChatModel），请检查对应配置"));

        AsyncIngestService.Job job = service.submit(file(), "o3", "rag2");
        await(job.getJobId());

        AsyncIngestService.Job done = service.get(job.getJobId());
        assertEquals("FAILED", done.getStatus());
        assertEquals(com.jrl.util.AiErrorResolver.MISSING_API_KEY_HINT, done.getError());
    }

    @Test
    @DisplayName("非法 mode 被拒绝")
    void invalidMode() {
        assertThrows(IllegalArgumentException.class, () -> service.submit(file(), "o1", "unknown"));
    }
}
