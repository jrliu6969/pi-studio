package com.jrl.cache;

import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ImageCache {

    // 缓存存储：MD5 -> (识别结果, 过期时间)
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "image-cache-cleaner");
        t.setDaemon(true);
        return t;
    });

    // 默认缓存时间：10分钟
    private static final long DEFAULT_TTL_MS = 10 * 60 * 1000;

    @Value("${flower.cache-max-entries:1000}")
    private int maxEntries;

    public ImageCache() {
        // 启动定时清理任务，每5分钟清理一次过期缓存
        cleaner.scheduleAtFixedRate(this::cleanExpiredCache, 5, 5, TimeUnit.MINUTES);
    }

    @PreDestroy
    public void shutdown() {
        cleaner.shutdownNow();
    }

    /**
     * 获取缓存
     */
    public String get(String md5) {
        CacheEntry entry = cache.get(md5);
        if (entry != null && !entry.isExpired()) {
            return entry.result;
        }
        if (entry != null && entry.isExpired()) {
            cache.remove(md5);
        }
        return null;
    }

    /**
     * 设置缓存
     */
    public void put(String md5, String result) {
        put(md5, result, DEFAULT_TTL_MS);
    }

    /**
     * 设置缓存（自定义过期时间）
     */
    public void put(String md5, String result, long ttlMs) {
        cache.put(md5, new CacheEntry(result, System.currentTimeMillis() + ttlMs));
        evictIfNeeded();
    }

    /** 超出容量上限时先清过期条目，再淘汰最早过期的条目。 */
    private void evictIfNeeded() {
        int cap = maxEntries > 0 ? maxEntries : 1000;
        if (cache.size() <= cap) {
            return;
        }
        cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
        while (cache.size() > cap) {
            String oldestKey = null;
            long oldestExpire = Long.MAX_VALUE;
            for (Map.Entry<String, CacheEntry> e : cache.entrySet()) {
                if (e.getValue().expireTime < oldestExpire) {
                    oldestExpire = e.getValue().expireTime;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) {
                break;
            }
            cache.remove(oldestKey);
        }
    }

    /**
     * 清除指定缓存
     */
    public void remove(String md5) {
        cache.remove(md5);
    }

    /**
     * 清除所有缓存
     */
    public void clear() {
        cache.clear();
    }

    /**
     * 获取缓存大小
     */
    public int size() {
        return cache.size();
    }

    /**
     * 清理过期缓存
     */
    private void cleanExpiredCache() {
        cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
    }

    private static class CacheEntry {
        String result;
        long expireTime;

        CacheEntry(String result, long expireTime) {
            this.result = result;
            this.expireTime = expireTime;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expireTime;
        }
    }
}
