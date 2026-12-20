package com.jrl.cache;

import com.jrl.common.AnswerResponse;
import com.jrl.rag2.ChineseTokenizer;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 语义答案缓存：问法不同但语义相近时复用已有答案，进一步省模型调用。
 *
 * <p>与 {@link AnswerCache} 的精确 key 不同，这里用中文分词后的词频向量做余弦相似度，
 * 取同租户下最相近且超过阈值的历史问题答案。默认阈值 0.82，避免"问 A 答 B"。</p>
 *
 * <p>默认关闭（{@code app.semantic-cache.enabled=false}）：精确缓存零误判，语义缓存有近似风险，
 * 让用户按需开启。开启后仅缓存 cacheable 的成功答案，与精确缓存一致。</p>
 */
@Service
public class SemanticAnswerCache {

    private static final Logger logger = LoggerFactory.getLogger(SemanticAnswerCache.class);

    private final ChineseTokenizer tokenizer = new ChineseTokenizer();
    private final Map<String, List<Entry>> byTenant = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "semantic-answer-cache-cleaner");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    @Value("${app.semantic-cache.enabled:false}")
    private boolean enabled;

    @Value("${app.semantic-cache.threshold:0.82}")
    private double threshold;

    @Value("${app.semantic-cache.ttl-minutes:10}")
    private long ttlMinutes;

    @Value("${app.semantic-cache.max-entries:500}")
    private int maxEntries;

    public SemanticAnswerCache() {
        cleaner.scheduleAtFixedRate(this::cleanExpired, 5, 5, TimeUnit.MINUTES);
    }

    @PreDestroy
    public void shutdown() {
        cleaner.shutdownNow();
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** 查询语义相近的答案；未开启或无可信命中时返回 null。 */
    public AnswerResponse get(String question, String tenant) {
        if (!enabled || question == null || question.isBlank()) {
            return null;
        }
        List<Entry> entries = byTenant.get(tenant == null ? "" : tenant);
        if (entries == null || entries.isEmpty()) {
            misses.incrementAndGet();
            return null;
        }
        Map<String, Integer> qVec = tokenizer.tokenize(question);
        if (qVec.isEmpty()) {
            misses.incrementAndGet();
            return null;
        }
        Entry best = null;
        double bestSim = 0;
        long now = System.currentTimeMillis();
        synchronized (entries) {
            for (Entry e : entries) {
                if (e.expireAt < now) {
                    continue;
                }
                double sim = cosine(qVec, e.vector);
                if (sim > bestSim) {
                    bestSim = sim;
                    best = e;
                }
            }
        }
        if (best != null && bestSim >= threshold) {
            hits.incrementAndGet();
            logger.info(
                    "[语义缓存] 命中 问题={} 相似度={} 复用={}",
                    abridge(question),
                    String.format("%.3f", bestSim),
                    abridge(best.question));
            return best.value;
        }
        misses.incrementAndGet();
        return null;
    }

    /** 存入答案；仅存可缓存答案，容量到上限时淘汰最老的一条。 */
    public void put(String question, String tenant, AnswerResponse value) {
        if (!enabled || !AnswerCache.cacheable(value) || question == null || question.isBlank()) {
            return;
        }
        Map<String, Integer> vec = tokenizer.tokenize(question);
        if (vec.isEmpty()) {
            return;
        }
        String key = tenant == null ? "" : tenant;
        List<Entry> entries = byTenant.computeIfAbsent(key, k -> new ArrayList<>());
        long ttl = ttlMinutes > 0 ? ttlMinutes : 10;
        synchronized (entries) {
            entries.add(new Entry(question, vec, value, System.currentTimeMillis() + ttl * 60 * 1000));
            while (entries.size() > maxEntries) {
                entries.remove(0);
            }
        }
        evictGlobalIfNeeded();
    }

    /** 所有租户共享全局容量上限：超出时淘汰最早过期的条目。 */
    private void evictGlobalIfNeeded() {
        int cap = maxEntries > 0 ? maxEntries : 500;
        while (size() > cap) {
            String evictTenant = null;
            Entry oldest = null;
            for (Map.Entry<String, List<Entry>> e : byTenant.entrySet()) {
                List<Entry> list = e.getValue();
                synchronized (list) {
                    for (Entry entry : list) {
                        if (oldest == null || entry.expireAt < oldest.expireAt) {
                            oldest = entry;
                            evictTenant = e.getKey();
                        }
                    }
                }
            }
            if (evictTenant == null || oldest == null) {
                return;
            }
            List<Entry> list = byTenant.get(evictTenant);
            if (list != null) {
                synchronized (list) {
                    list.remove(oldest);
                }
            }
        }
    }

    /** 余弦相似度（词频向量），值域 [0,1]。 */
    static double cosine(Map<String, Integer> a, Map<String, Integer> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Map<String, Integer> smaller = a.size() <= b.size() ? a : b;
        Map<String, Integer> larger = a.size() <= b.size() ? b : a;
        double dot = 0, normA = 0, normB = 0;
        for (Map.Entry<String, Integer> e : a.entrySet()) {
            normA += (double) e.getValue() * e.getValue();
        }
        for (Map.Entry<String, Integer> e : b.entrySet()) {
            normB += (double) e.getValue() * e.getValue();
        }
        for (Map.Entry<String, Integer> e : smaller.entrySet()) {
            Integer v = larger.get(e.getKey());
            if (v != null) {
                dot += (double) e.getValue() * v;
            }
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private void cleanExpired() {
        long now = System.currentTimeMillis();
        byTenant.values().forEach(entries -> {
            synchronized (entries) {
                entries.removeIf(e -> e.expireAt < now);
            }
        });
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
        return byTenant.values().stream().mapToInt(List::size).sum();
    }

    public void clear() {
        byTenant.clear();
        hits.set(0);
        misses.set(0);
    }

    private static String abridge(String s) {
        return s.length() <= 20 ? s : s.substring(0, 20) + "…";
    }

    private static class Entry {
        final String question;
        final Map<String, Integer> vector;
        final AnswerResponse value;
        final long expireAt;

        Entry(String question, Map<String, Integer> vector, AnswerResponse value, long expireAt) {
            this.question = question;
            this.vector = vector;
            this.value = value;
            this.expireAt = expireAt;
        }
    }
}
