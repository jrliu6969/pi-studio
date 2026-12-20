package com.jrl.store.impl;

import com.jrl.store.KeyValueStore;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地内存存储实现：仅在未配置 MySQL / MySQL 不可用时作为临时降级方案。
 * 进程重启后数据全部丢失；生产与持久化请使用 MySQL（MysqlKeyValueStore）。
 */
public class InMemoryKeyValueStore implements KeyValueStore, AutoCloseable {

    private record Entry(String value, long expireAt) {
        boolean expired() {
            return expireAt > 0 && System.currentTimeMillis() >= expireAt;
        }
    }

    private final ConcurrentHashMap<String, ConcurrentHashMap<String, Entry>> data = new ConcurrentHashMap<>();

    private static String ns(String namespace) {
        return namespace == null || namespace.isBlank() ? "default" : namespace;
    }

    @Override
    public void put(String namespace, String key, String value) {
        put(namespace, key, value, Duration.ZERO);
    }

    @Override
    public void put(String namespace, String key, String value, Duration ttl) {
        long expireAt = ttl == null || ttl.isZero() || ttl.isNegative()
                ? 0 : System.currentTimeMillis() + ttl.toMillis();
        data.computeIfAbsent(ns(namespace), k -> new ConcurrentHashMap<>())
                .put(key, new Entry(value, expireAt));
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        ConcurrentHashMap<String, Entry> map = data.get(ns(namespace));
        if (map == null) {
            return Optional.empty();
        }
        Entry entry = map.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expired()) {
            map.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public void delete(String namespace, String key) {
        ConcurrentHashMap<String, Entry> map = data.get(ns(namespace));
        if (map != null) {
            map.remove(key);
        }
    }

    @Override
    public int deleteNamespace(String namespace) {
        Map<String, Entry> removed = data.remove(ns(namespace));
        return removed == null ? 0 : removed.size();
    }

    @Override
    public long count(String namespace) {
        ConcurrentHashMap<String, Entry> map = data.get(ns(namespace));
        if (map == null) {
            return 0;
        }
        map.entrySet().removeIf(e -> e.getValue().expired());
        return map.size();
    }

    @Override
    public long increment(String namespace, String key, long delta) {
        ConcurrentHashMap<String, Entry> map = data.computeIfAbsent(ns(namespace), k -> new ConcurrentHashMap<>());
        while (true) {
            Entry current = map.get(key);
            long base = 0;
            if (current != null && !current.expired()) {
                try {
                    base = Long.parseLong(current.value());
                } catch (NumberFormatException ignored) {
                    base = 0;
                }
            }
            long next = base + delta;
            long expireAt = (current == null || current.expired()) ? 0 : current.expireAt();
            Entry updated = new Entry(String.valueOf(next), expireAt);
            if (current == null ? map.putIfAbsent(key, updated) == null : map.replace(key, current, updated)) {
                return next;
            }
        }
    }

    @Override
    public Map<String, String> entries(String namespace) {
        ConcurrentHashMap<String, Entry> map = data.get(ns(namespace));
        if (map == null) {
            return Map.of();
        }
        map.entrySet().removeIf(e -> e.getValue().expired());
        Map<String, String> result = new LinkedHashMap<>();
        map.forEach((key, entry) -> result.put(key, entry.value()));
        return result;
    }

    @Override
    public String backend() {
        return "memory";
    }

    @Override
    public void close() {
        // 无需释放资源
    }
}
