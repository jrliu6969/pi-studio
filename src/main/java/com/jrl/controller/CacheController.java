package com.jrl.controller;

import com.jrl.cache.AnswerCache;
import com.jrl.common.Result;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** 缓存观测端点：答案缓存命中率与识花图片缓存容量。 */
@RestController
@RequestMapping("/cache")
public class CacheController {

    @Autowired(required = false)
    private AnswerCache answerCache;

    @Autowired(required = false)
    private com.jrl.cache.SemanticAnswerCache semanticAnswerCache;

    @Autowired
    private com.jrl.service.FlowerService flowerService;

    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (answerCache != null) {
            m.put("answerCacheSize", answerCache.size());
            m.put("answerHits", answerCache.getHits());
            m.put("answerMisses", answerCache.getMisses());
            m.put("answerHitRate", Math.round(answerCache.getHitRate() * 1000) / 1000.0);
        }
        if (semanticAnswerCache != null) {
            m.put("semanticCacheEnabled", semanticAnswerCache.isEnabled());
            m.put("semanticCacheSize", semanticAnswerCache.size());
            m.put("semanticHits", semanticAnswerCache.getHits());
            m.put("semanticMisses", semanticAnswerCache.getMisses());
            m.put("semanticHitRate", Math.round(semanticAnswerCache.getHitRate() * 1000) / 1000.0);
        }
        m.put("imageCacheSize", flowerService.getCacheSize());
        return Result.success(m);
    }

    @DeleteMapping("/clear")
    public Result<String> clear() {
        if (answerCache != null) {
            answerCache.clear();
        }
        if (semanticAnswerCache != null) {
            semanticAnswerCache.clear();
        }
        flowerService.clearCache();
        return Result.success("缓存已清空");
    }
}
