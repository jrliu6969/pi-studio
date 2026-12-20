package com.jrl.cache;

import com.jrl.common.AnswerResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * RAG 答案缓存：key = 租户 + 问题 + 历史的哈希，命中直接返回，省一次大模型调用。
 * 只缓存成功答案；"根据已知信息无法回答"等兜底文本不缓存，避免错误被固化。
 */
@Service
public class AnswerCache {

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "answer-cache-cleaner");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    @Value("${app.answer-cache.ttl-minutes:5}")
    private long ttlMinutes;

    @Value("${app.answer-cache.max-entries:1000}")
    private int maxEntries;

    public AnswerCache() {
        cleaner.scheduleAtFixedRate(this::cleanExpired, 5, 5, TimeUnit.MINUTES);
    }

    public AnswerResponse get(String key) {
        CacheEntry e = cache.get(key);
        if (e == null) {
            misses.incrementAndGet();
            return null;
        }
        if (e.isExpired()) {
            cache.remove(key);
            misses.incrementAndGet();
            return null;
        }
        hits.incrementAndGet();
        return e.value;
    }

    public void put(String key, AnswerResponse value) {
        long ttl = ttlMinutes > 0 ? ttlMinutes : 5;
        cache.put(key, new CacheEntry(value, System.currentTimeMillis() + ttl * 60 * 1000));
        evictIfNeeded();
    }

    /** 超出容量上限时先清过期条目，再从最早过期的开始淘汰，防止内存无限增长。 */
    private void evictIfNeeded() {
        int cap = maxEntries > 0 ? maxEntries : 1000;
        if (cache.size() <= cap) {
            return;
        }
        cache.entrySet().removeIf(e -> e.getValue().isExpired());
        while (cache.size() > cap) {
            String oldestKey = null;
            long oldestExpire = Long.MAX_VALUE;
            for (Map.Entry<String, CacheEntry> e : cache.entrySet()) {
                if (e.getValue().expireAt < oldestExpire) {
                    oldestExpire = e.getValue().expireAt;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) {
                break;
            }
            cache.remove(oldestKey);
        }
    }

    /** 判断答案是否值得缓存：兜底/失败文本不入缓存。 */
    public static boolean cacheable(AnswerResponse response) {
        if (response == null || response.getAnswer() == null) {
            return false;
        }
        String a = response.getAnswer().trim();
        if (a.isEmpty()) {
            return false;
        }
        String[] skip = {"根据已知信息无法回答", "生成回答时发生错误", "无法回答", "不知道"};
        for (String s : skip) {
            if (a.contains(s)) {
                return false;
            }
        }
        return true;
    }

    public long getHits() {
        return hits.get();
    }

    public long getMisses() {
        return misses.get();
    }

    public double getHitRate() {
        long h = hits.get();
        long total = h + misses.get();
        return total == 0 ? 0.0 : (double) h / total;
    }

    public int size() {
        return cache.size();
    }

    public void clear() {
        cache.clear();
        hits.set(0);
        misses.set(0);
    }

    private void cleanExpired() {
        cache.entrySet().removeIf(e -> e.getValue().isExpired());
    }

    private static class CacheEntry {
        final AnswerResponse value;
        long expireAt;

        CacheEntry(AnswerResponse value, long expireAt) {
            this.value = value;
            this.expireAt = expireAt;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
