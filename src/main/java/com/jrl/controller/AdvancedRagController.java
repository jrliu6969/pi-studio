package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.AnswerResponse;
import com.jrl.common.Result;
import com.jrl.common.StreamResponse;
import com.jrl.service.AdvancedRagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/rag/advanced")
public class AdvancedRagController {

    private static final Logger logger = LoggerFactory.getLogger(AdvancedRagController.class);

    private final AdvancedRagService advancedRagService;

    public AdvancedRagController(AdvancedRagService advancedRagService) {
        this.advancedRagService = advancedRagService;
    }

    /**
     * 模块化 RAG 问答（支持历史会话），返回值中答案与引用分离。
     */
    @PostMapping("/ask")
    @RateLimit(key = "rag-adv-ask", timeWindow = 60, maxRequests = 20)
    public Result<AnswerResponse> ask(@RequestParam String question,
                                      @RequestParam(required = false) String organId,
                                      @RequestParam(required = false) List<String> categories,
                                      @RequestBody(required = false) List<Map<String, String>> history) {
        List<Map<String, String>> safeHistory = history == null ? new ArrayList<>() : history;
        logger.info("模块化RAG问答 - 问题: {}, 机构: {}, 分类: {}, 历史轮数: {}",
                question, organId, categories, safeHistory.size());
        AnswerResponse answer = advancedRagService.askWithOrgan(question, organId, safeHistory, categories);
        return Result.success(answer);
    }

    @PostMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(key = "rag-adv-stream", timeWindow = 60, maxRequests = 10)
    public Flux<StreamResponse> askStream(@RequestParam String question,
                                          @RequestParam(required = false) String organId,
                                          @RequestParam(required = false) List<String> categories,
                                          @RequestBody(required = false) List<Map<String, String>> history) {
        List<Map<String, String>> safeHistory = history == null ? new ArrayList<>() : history;
        return advancedRagService.askWithOrganStream(question, organId, safeHistory, categories);
    }

    @PostMapping("/ingest")
    @RateLimit(key = "rag-adv-ingest", timeWindow = 60, maxRequests = 5)
    public Result<Integer> ingest(@RequestParam("file") MultipartFile file,
                                  @RequestParam String organId,
                                  @RequestParam(required = false) String category) throws IOException {
        logger.info("文档入库 - 文件: {}, 机构: {}, 分类: {}", file.getOriginalFilename(), organId, category);
        int count = advancedRagService.ingestDocument(file, organId, category);
        return Result.success(count);
    }

    @DeleteMapping("/documents")
    public Result<String> deleteDocuments(@RequestParam String organId) {
        advancedRagService.deleteDocuments(organId);
        return Result.success("已删除机构 " + organId + " 的全部知识库文档");
    }
}
