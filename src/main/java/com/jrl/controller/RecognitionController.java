package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.RecognitionResponse;
import com.jrl.common.Result;
import com.jrl.service.RecognitionService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 通用拍照识别入口：花卉植物 / 动物 / 物品 三大领域，30 个细化分支。
 * 历史识花接口 /flower/* 保持不变，本接口为多领域扩展。
 */
@RestController
@RequestMapping("/recognition")
public class RecognitionController {

    private final RecognitionService recognitionService;

    public RecognitionController(RecognitionService recognitionService) {
        this.recognitionService = recognitionService;
    }

    /** 领域与细化分支目录。 */
    @GetMapping("/catalog")
    public Result<List<Map<String, Object>>> catalog() {
        return Result.success(recognitionService.catalog());
    }

    /** 查询参数方式选择分支：POST /recognition/{domain}?branch=xxx。 */
    @PostMapping("/{domain}")
    @RateLimit(key = "recognition", timeWindow = 60, maxRequests = 20)
    public Result<RecognitionResponse> recognize(
            @PathVariable String domain,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String branch,
            @RequestParam(required = false) String question)
            throws IOException {
        return Result.success(recognitionService.recognize(domain, branch, file, question));
    }

    /** 路径方式选择分支：POST /recognition/{domain}/{branch}。 */
    @PostMapping("/{domain}/{branch}")
    @RateLimit(key = "recognition", timeWindow = 60, maxRequests = 20)
    public Result<RecognitionResponse> recognizeByBranch(
            @PathVariable String domain,
            @PathVariable String branch,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String question)
            throws IOException {
        return Result.success(recognitionService.recognize(domain, branch, file, question));
    }
}
