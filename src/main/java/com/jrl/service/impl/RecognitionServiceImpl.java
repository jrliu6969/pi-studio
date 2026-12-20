package com.jrl.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.cache.ImageCache;
import com.jrl.common.RecognitionCatalog;
import com.jrl.common.RecognitionResponse;
import com.jrl.common.TraceContext;
import com.jrl.service.RecognitionService;
import com.jrl.service.VisionService;
import com.jrl.util.MD5Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 拍照识别实现：领域分支目录决定提示词，底层复用 VisionService 的
 * 图片压缩、硬超时、预算校验与错误归一化能力；结果按「领域+分支+图片哈希+问题」缓存。
 */
@Service
public class RecognitionServiceImpl implements RecognitionService {

    private static final Logger logger = LoggerFactory.getLogger(RecognitionServiceImpl.class);
    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final VisionService visionService;
    private final ImageCache imageCache;
    private final ObjectMapper objectMapper;

    @Value("${flower.model:qwen3-vl-plus}")
    private String modelName;

    @Value("${recognition.cache-ttl-minutes:10}")
    private long cacheTtlMinutes;

    public RecognitionServiceImpl(VisionService visionService, ImageCache imageCache,
                                  ObjectMapper objectMapper) {
        this.visionService = visionService;
        this.imageCache = imageCache;
        this.objectMapper = objectMapper;
    }

    @Override
    public RecognitionResponse recognize(String domainKey, String branchKey,
                                         MultipartFile file, String question) throws IOException {
        long start = System.currentTimeMillis();
        RecognitionCatalog.Domain domain = RecognitionCatalog.findDomain(domainKey)
                .orElseThrow(() -> new IllegalArgumentException(
                        "不支持的识别领域：" + domainKey + "（可选：flower / animal / object）"));
        RecognitionCatalog.Branch branch = RecognitionCatalog.findBranch(domain, branchKey)
                .orElseThrow(() -> new IllegalArgumentException(
                        "不支持的识别分支：" + branchKey + "（可选：" + RecognitionCatalog.branchKeys(domain) + "）"));

        validateFile(file);

        String effectiveQuestion = (question == null || question.isBlank())
                ? branch.defaultQuestion() : question.trim();
        byte[] bytes = file.getBytes();
        String cacheKey = "rec:" + domain.key() + ":" + branch.key() + ":"
                + MD5Util.getMD5(bytes) + ":" + effectiveQuestion;

        String answer = imageCache.get(cacheKey);
        boolean cached = answer != null;
        if (!cached) {
            answer = visionService.describe(bytes, branch.systemPrompt(), effectiveQuestion);
            long ttl = cacheTtlMinutes > 0 ? cacheTtlMinutes : 10;
            imageCache.put(cacheKey, answer, ttl * 60 * 1000);
            logger.info("[拍照识别] 领域={} 分支={} 模型={} 耗时={}ms traceId={}",
                    domain.key(), branch.key(), modelName,
                    System.currentTimeMillis() - start, TraceContext.current());
        } else {
            logger.info("[拍照识别] 缓存命中 领域={} 分支={} traceId={}",
                    domain.key(), branch.key(), TraceContext.current());
        }

        RecognitionResponse out = new RecognitionResponse();
        out.setDomain(domain.key());
        out.setDomainLabel(domain.label());
        out.setBranch(branch.key());
        out.setBranchLabel(branch.label());
        out.setModel(modelName);
        out.setAnswer(answer == null ? "" : answer.trim());
        out.setData(parseJson(out.getAnswer()));
        out.setCached(cached);
        out.setTraceId(TraceContext.current());
        out.setElapsedMs(System.currentTimeMillis() - start);
        return out;
    }

    @Override
    public List<Map<String, Object>> catalog() {
        return RecognitionCatalog.catalogView();
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择图片文件");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException("只支持图片格式文件（JPG / PNG / WEBP）");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("图片过大，请控制在 10MB 以内");
        }
    }

    /** 宽松解析模型 JSON 输出：容忍 ```json 代码块、前后解释文字；解析失败返回 null。 */
    Map<String, Object> parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        try {
            if (text.startsWith("```")) {
                int first = text.indexOf('\n');
                int last = text.lastIndexOf("```");
                if (first > 0 && last > first) {
                    text = text.substring(first + 1, last).trim();
                }
            }
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start < 0 || end <= start) {
                return null;
            }
            return objectMapper.readValue(text.substring(start, end + 1), MAP_TYPE);
        } catch (Exception e) {
            logger.debug("[拍照识别] JSON 解析失败，回退原始文本: {}", e.getMessage());
            return null;
        }
    }
}