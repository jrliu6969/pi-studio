package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.FlowerRagResponse;
import com.jrl.common.MultimodalResponse;
import com.jrl.common.Result;
import com.jrl.service.MultimodalService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 多模态入口：识花×知识库联动、通用图片问答、多图诊断、场景清单。
 */
@RestController
@RequestMapping("/multimodal")
public class MultimodalController {

    private static final Logger logger = LoggerFactory.getLogger(MultimodalController.class);

    private final MultimodalService multimodalService;

    public MultimodalController(MultimodalService multimodalService) {
        this.multimodalService = multimodalService;
    }

    /** M1：识花联动知识库。 */
    @PostMapping("/flower-rag")
    @RateLimit(key = "flower-rag", timeWindow = 60, maxRequests = 10)
    public Result<FlowerRagResponse> flowerRag(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String organId,
            @RequestParam(required = false) String question) {
        if (file.isEmpty()) {
            return Result.badRequest("请选择图片文件");
        }
        long start = System.currentTimeMillis();
        try {
            FlowerRagResponse out = multimodalService.flowerRag(file, organId, question);
            logger.info("[多模态] flower-rag 完成 耗时={}ms", System.currentTimeMillis() - start);
            return Result.success(out);
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            logger.warn("[多模态] flower-rag 失败: {}", e.getMessage());
            return Result.error(e.getMessage());
        }
    }

    /** M2：单图通用问答。 */
    @PostMapping("/image-chat")
    @RateLimit(key = "image-chat", timeWindow = 60, maxRequests = 15)
    public Result<MultimodalResponse> imageChat(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String question) {
        if (file.isEmpty()) {
            return Result.badRequest("请选择图片文件");
        }
        try {
            return Result.success(multimodalService.imageChat(file, scene, question));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            logger.warn("[多模态] image-chat 失败: {}", e.getMessage());
            return Result.error(e.getMessage());
        }
    }

    /** M3：多图对比 / 病害诊断。 */
    @PostMapping("/diagnose")
    @RateLimit(key = "diagnose", timeWindow = 60, maxRequests = 8)
    public Result<MultimodalResponse> diagnose(
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String question) {
        try {
            return Result.success(multimodalService.diagnose(files, scene, question));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            logger.warn("[多模态] diagnose 失败: {}", e.getMessage());
            return Result.error(e.getMessage());
        }
    }

    /** 场景模板清单。 */
    @GetMapping("/scenes")
    public Result<List<Map<String, String>>> scenes() {
        return Result.success(multimodalService.scenes());
    }
}
