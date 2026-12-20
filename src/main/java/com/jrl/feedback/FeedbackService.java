package com.jrl.feedback;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 回答反馈收集：点赞/点踩记录落 KeyValueStore，供准确度评测与提示词/检索调优使用。
 */
@Service
public class FeedbackService {

    private static final Logger logger = LoggerFactory.getLogger(FeedbackService.class);
    private static final String NS = "feedback";

    private final KeyValueStore store;
    private final ObjectMapper mapper;

    public FeedbackService(KeyValueStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public FeedbackRecord submit(FeedbackRecord req) {
        if (req == null) {
            throw new IllegalArgumentException("反馈内容不能为空");
        }
        String rating = req.getRating() == null ? "" : req.getRating().trim().toLowerCase();
        if (!"up".equals(rating) && !"down".equals(rating)) {
            throw new IllegalArgumentException("rating 仅支持 up 或 down");
        }
        req.setRating(rating);
        req.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        req.setCreatedAt(System.currentTimeMillis());
        if (req.getTraceId() == null || req.getTraceId().isBlank()) {
            req.setTraceId(com.jrl.common.TraceContext.current());
        }
        try {
            store.put(NS, req.getId(), mapper.writeValueAsString(req));
        } catch (Exception e) {
            throw new IllegalStateException("保存反馈失败", e);
        }
        logger.info(
                "[反馈] rating={} mode={} session={} message={} reason={}",
                rating,
                req.getMode(),
                req.getSessionId(),
                req.getMessageId(),
                req.getReason());
        return req;
    }

    public List<FeedbackRecord> list(int limit) {
        List<FeedbackRecord> all = new ArrayList<>();
        for (String raw : store.entries(NS).values()) {
            try {
                all.add(mapper.readValue(raw, FeedbackRecord.class));
            } catch (Exception e) {
                logger.warn("[反馈] 解析记录失败: {}", e.getMessage());
            }
        }
        all.sort(Comparator.comparingLong(FeedbackRecord::getCreatedAt).reversed());
        int max = limit <= 0 ? 50 : Math.min(limit, 500);
        return all.size() > max ? new ArrayList<>(all.subList(0, max)) : all;
    }

    public Map<String, Object> stats() {
        List<FeedbackRecord> all = list(500);
        int up = 0;
        int down = 0;
        Map<String, int[]> byMode = new LinkedHashMap<>();
        for (FeedbackRecord r : all) {
            if ("up".equals(r.getRating())) {
                up++;
            } else if ("down".equals(r.getRating())) {
                down++;
            }
            String mode = r.getMode() == null || r.getMode().isBlank() ? "unknown" : r.getMode();
            int[] counts = byMode.computeIfAbsent(mode, k -> new int[2]);
            if ("up".equals(r.getRating())) {
                counts[0]++;
            } else if ("down".equals(r.getRating())) {
                counts[1]++;
            }
        }
        int total = up + down;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("up", up);
        out.put("down", down);
        out.put("upRate", total == 0 ? 0.0 : Math.round(up * 1000.0 / total) / 1000.0);
        Map<String, Object> modes = new LinkedHashMap<>();
        byMode.forEach((mode, counts) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("up", counts[0]);
            m.put("down", counts[1]);
            modes.put(mode, m);
        });
        out.put("byMode", modes);
        return out;
    }
}
