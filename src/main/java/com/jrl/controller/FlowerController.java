package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.service.FlowerService;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/flower")
public class FlowerController {

    private static final Logger logger = LoggerFactory.getLogger(FlowerController.class);

    @Autowired
    private FlowerService flowerService;

    /**
     * 方式1：通过本地图片路径识别
     */
    @GetMapping("/recognize")
    @RateLimit(key = "recognize", timeWindow = 60, maxRequests = 20)
    public Result<String> recognizeByPath(@RequestParam String path,
                                          @RequestParam(required = false) String question) {
        logger.info("识别请求 - 路径: {}, 问题: {}", path, question);
        long startTime = System.currentTimeMillis();
        String result = flowerService.recognizeFlowerByPath(path, question);
        logger.info("识别完成 - 路径: {}, 耗时: {}ms", path, System.currentTimeMillis() - startTime);
        // 与上传接口保持一致：参数类失败必须以非 200 返回，否则前端会误标为成功
        if (isFailureText(result)) {
            return Result.badRequest(result);
        }
        return Result.success(result);
    }

    /**
     * 方式2：前端直接上传图片文件
     */
    @PostMapping("/upload")
    @RateLimit(timeWindow = 60, maxRequests = 10)
    public Result<String> recognizeByUpload(@RequestParam("file") MultipartFile file,
                                            @RequestParam(required = false) String question) throws IOException {
        logger.info("上传识别请求 - 文件名: {}, 大小: {}KB, 问题: {}",
                file.getOriginalFilename(), file.getSize() / 1024, question);

        if (file.isEmpty()) {
            return Result.badRequest("请选择图片文件");
        }

        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            return Result.badRequest("只支持图片格式文件，请上传 JPG、PNG 或 WEBP 格式的图片");
        }

        long startTime = System.currentTimeMillis();
        String result = flowerService.recognizeFlowerByMultipartFile(file, question);
        long cost = System.currentTimeMillis() - startTime;

        if (isFailureText(result)) {
            logger.warn("识别未成功 - 文件名: {}, 结果: {}, 耗时: {}ms", file.getOriginalFilename(), result, cost);
            return Result.error(result);
        }

        logger.info("识别成功 - 文件名: {}, 耗时: {}ms", file.getOriginalFilename(), cost);
        return Result.success(result);
    }

    /** service 层以普通字符串返回的"失败提示"前缀，统一在此判定，避免遗漏导致前端误判成功。 */
    private boolean isFailureText(String result) {
        if (result == null) {
            return true;
        }
        String[] prefixes = {"未能识别", "请选择", "只支持", "无法", "图片", "没有识别出", "本地路径"};
        for (String p : prefixes) {
            if (result.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    @GetMapping("/health")
    public Result<String> health() {
        return Result.success("OK");
    }

    @GetMapping("/cache/stats")
    public Result<Integer> cacheStats() {
        int size = flowerService.getCacheSize();
        logger.info("缓存统计 - 当前缓存数量: {}", size);
        return Result.success(size);
    }

    @DeleteMapping("/cache/clear")
    public Result<String> clearCache() {
        flowerService.clearCache();
        logger.info("缓存已清除");
        return Result.success("缓存已清除");
    }
}
