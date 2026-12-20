package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Rag2Response;
import com.jrl.common.Result;
import com.jrl.service.Rag2Service;
import com.jrl.util.AiErrorResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** RAG 2.0 入口：问答、父子切片入库、索引重建、状态。 */
@RestController
@RequestMapping("/rag/v2")
public class Rag2Controller {

    private static final Logger logger = LoggerFactory.getLogger(Rag2Controller.class);
    private final Rag2Service rag2Service;

    public Rag2Controller(Rag2Service rag2Service) {
        this.rag2Service = rag2Service;
    }

    @PostMapping("/ask")
    @RateLimit(key = "rag2-ask", timeWindow = 60, maxRequests = 15)
    public Result<Rag2Response> ask(
            @RequestParam String question,
            @RequestParam(required = false) String organId,
            @RequestParam(required = false) List<String> categories,
            @RequestBody(required = false) List<Map<String, String>> history) {
        List<Map<String, String>> safe = history == null ? new ArrayList<>() : history;
        try {
            return Result.success(rag2Service.ask(question, organId, safe, categories));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            logger.warn("[RAG2] 问答失败: {}", e.getMessage());
            String message =
                    AiErrorResolver.isMissingModelKey(e) ? AiErrorResolver.MISSING_API_KEY_HINT : e.getMessage();
            return Result.error(message == null || message.isBlank() ? "问答失败，请稍后重试" : message);
        }
    }

    @PostMapping("/ingest")
    @RateLimit(key = "rag2-ingest", timeWindow = 60, maxRequests = 5)
    public Result<Integer> ingest(
            @RequestParam("file") MultipartFile file,
            @RequestParam String organId,
            @RequestParam(required = false) String category) {
        if (file.isEmpty()) {
            return Result.badRequest("请选择文件");
        }
        try {
            return Result.success(rag2Service.ingest(file, organId, category));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            logger.warn("[RAG2] 入库失败: {}", e.getMessage());
            String message =
                    AiErrorResolver.isMissingModelKey(e) ? AiErrorResolver.MISSING_API_KEY_HINT : e.getMessage();
            return Result.error(message == null || message.isBlank() ? "入库失败" : message);
        }
    }

    @PostMapping("/reindex")
    @RateLimit(key = "rag2-reindex", timeWindow = 60, maxRequests = 3)
    public Result<Integer> reindex(@RequestParam(required = false) String organId) {
        return Result.success(rag2Service.reindex(organId));
    }

    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.success(rag2Service.status());
    }

    private static String friendly(Throwable e, String fallback) {
        if (AiErrorResolver.isMissingModelKey(e)) {
            return AiErrorResolver.MISSING_API_KEY_HINT;
        }
        if (AiErrorResolver.isQdrantUnavailable(e)) {
            return AiErrorResolver.QDRANT_UNAVAILABLE_HINT;
        }
        return fallback;
    }
}
