package com.jrl.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.Rag2Response;
import com.jrl.rag2.Rag2QualityMetrics;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.Rag2Service;
import com.jrl.store.impl.InMemoryKeyValueStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvalServiceTest {

    @Mock private Rag2Service rag2Service;
    @Mock private AdvancedRagService advancedRagService;

    private InMemoryKeyValueStore store;
    private EvalService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        store = new InMemoryKeyValueStore();
        service = new EvalService(rag2Service, advancedRagService,
                new Rag2QualityMetrics(), store, new ObjectMapper());
    }

    private Rag2Response okResponse(String answer, String refContent) {
        Rag2Response r = new Rag2Response();
        r.setAnswer(answer);
        r.setReferences(List.of(Map.of("filename", "doc.pdf", "content", refContent)));
        return r;
    }

    @Test
    @DisplayName("自定义题目评测：统计命中率、相关性与忠实度，并持久化最近报告")
    void runCustomCases() {
        when(rag2Service.ask(eq("月季怎么养"), eq("o1"), anyList(), anyList()))
                .thenReturn(okResponse("月季喜阳光，勤浇水", "月季养护方法：喜阳光，勤浇水"));
        when(rag2Service.ask(eq("北极熊生活在哪里"), eq("o1"), anyList(), anyList()))
                .thenReturn(okResponse("北极熊生活在北极地区", "北极熊栖息在北极冰川"));

        EvalRequest req = new EvalRequest();
        req.setOrganId("o1");
        req.setLimit(5);
        req.setCases(List.of(
                new EvalCase("c1", "月季怎么养", "月季"),
                new EvalCase("c2", "北极熊生活在哪里", "北极")));

        EvalReport report = service.run(req);

        assertEquals("rag2", report.getMode());
        assertEquals(2, report.getTotal());
        assertEquals(2, report.getSucceeded());
        assertEquals(1.0, report.getRetrievalHitRate(), 0.0001);
        assertTrue(report.getAvgAnswerRelevance() > 0);
        assertTrue(report.getAvgFaithfulness() > 0);
        assertEquals(1.0, report.getCases().get(0).getCitationCoverage(), 0.0001);
        assertEquals(Boolean.TRUE, report.getCases().get(0).getRetrievalHit());
        assertNotNull(service.latest());
        assertTrue(store.get("eval-report", "latest").isPresent(), "最近报告应持久化");
    }

    @Test
    @DisplayName("单题异常不影响整体评测，结果记录 error 且失败不计入成功数")
    void failureRecorded() {
        when(rag2Service.ask(eq("会失败"), any(), anyList(), anyList()))
                .thenThrow(new RuntimeException("模型超时"));
        EvalRequest req = new EvalRequest();
        req.setCases(List.of(new EvalCase("c1", "会失败", null)));

        EvalReport report = service.run(req);
        assertEquals(1, report.getTotal());
        assertEquals(0, report.getSucceeded());
        assertNotNull(report.getCases().get(0).getError());
        assertTrue(report.getCases().get(0).getError().contains("模型超时"));
    }

    @Test
    @DisplayName("不传题目时使用内置评测集，limit 控制题量")
    void defaultDatasetWithLimit() {
        when(rag2Service.ask(anyString(), any(), anyList(), anyList()))
                .thenReturn(okResponse("通用回答", "通用资料"));
        EvalRequest req = new EvalRequest();
        req.setOrganId("o1");
        req.setLimit(2);

        EvalReport report = service.run(req);
        assertEquals(2, report.getTotal());
        verify(rag2Service, times(2)).ask(anyString(), eq("o1"), anyList(), anyList());
    }

    @Test
    @DisplayName("advanced 模式调用高级 RAG 服务")
    void advancedMode() {
        when(advancedRagService.askWithOrgan(eq("问题"), eq("o1"), anyList(), anyList()))
                .thenReturn(new com.jrl.common.AnswerResponse("答案", List.of(Map.of("content", "资料"))));
        EvalRequest req = new EvalRequest();
        req.setOrganId("o1");
        req.setMode("advanced");
        req.setCases(List.of(new EvalCase("c1", "问题", null)));

        EvalReport report = service.run(req);
        assertEquals("advanced", report.getMode());
        assertEquals(1, report.getSucceeded());
        verify(advancedRagService).askWithOrgan(eq("问题"), eq("o1"), anyList(), anyList());
    }
}