package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.service.AsyncIngestService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** 异步入库接口：提交后立即返回 jobId，客户端轮询任务状态。 */
@RestController
@RequestMapping("/rag/ingest")
public class AsyncIngestController {

    private final AsyncIngestService asyncIngestService;

    public AsyncIngestController(AsyncIngestService asyncIngestService) {
        this.asyncIngestService = asyncIngestService;
    }

    @PostMapping("/async")
    @RateLimit(key = "rag-async-ingest", timeWindow = 60, maxRequests = 5)
    public Result<AsyncIngestService.Job> submit(
            @RequestParam("file") MultipartFile file,
            @RequestParam String organId,
            @RequestParam(required = false, defaultValue = "advanced") String mode,
            @RequestParam(required = false) String category) {
        try {
            return Result.success(asyncIngestService.submit(file, organId, mode, category));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        }
    }

    @GetMapping("/jobs/{jobId}")
    public Result<AsyncIngestService.Job> job(@PathVariable String jobId) {
        AsyncIngestService.Job job = asyncIngestService.get(jobId);
        return job == null ? Result.notFound("任务不存在") : Result.success(job);
    }

    @GetMapping("/jobs")
    public Result<List<AsyncIngestService.Job>> jobs() {
        return Result.success(asyncIngestService.list());
    }
}