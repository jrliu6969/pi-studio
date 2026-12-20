package com.jrl.store;

import java.time.Duration;
import java.util.Optional;

/**
 * 通用键值存储抽象：缓存、额度计数、Agent 会话、BM25 索引都落在这一层。
 *
 * <p>默认实现是进程内 ConcurrentHashMap（零依赖、开箱可用）；
 * 统一由 MySQL 持久化（MysqlKeyValueStore）。
 * 业务代码只依赖本接口，切换存储不改一行业务代码。
 */
public interface KeyValueStore {

    void put(String namespace, String key, String value);

    void put(String namespace, String key, String value, Duration ttl);

    Optional<String> get(String namespace, String key);

    void delete(String namespace, String key);

    /** 删除整个命名空间，返回删除条数。 */
    int deleteNamespace(String namespace);

    /** 命名空间下的键数量。 */
    long count(String namespace);

    /** 原子自增并返回新值（用于额度计数）；不存在时从 0 开始。 */
    long increment(String namespace, String key, long delta);

    /** 命名空间下全部键值对，用于索引恢复等批量场景。 */
    java.util.Map<String, String> entries(String namespace);

    /** 当前存储实现标识（memory / mysql），仅用于启动自检与健康信息展示。 */
    default String backend() {
        return "unknown";
    }
}
