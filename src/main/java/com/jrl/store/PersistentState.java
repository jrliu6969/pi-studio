package com.jrl.store;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * 有状态组件的持久化薄封装：把额度统计、限流计数、JWT 黑名单从纯内存搬到 KeyValueStore。
 *
 * <p>设计约束（保护存量）：这三个组件在单测里都是直接 new 出来的，构造签名不能改。
 * 因此本类用「setter 可选注入 + 内存回退」：容器里有 KeyValueStore 时自动持久化，
 * 测试直接 new 时 store 为 null，全部走内存，既有测试行为完全不变。</p>
 *
 * <p>所有写操作对 store 异常做容错——存储不可用不应让业务接口崩掉，
 * 只降级为内存态并打一条告警日志。</p>
 */
@Component
public class PersistentState {

    private static final Logger logger = LoggerFactory.getLogger(PersistentState.class);

    private volatile KeyValueStore store;

    @Autowired
    public void setStore(KeyValueStore store) {
        this.store = store;
    }

    public boolean isPersistent() {
        return store != null;
    }

    public void put(String namespace, String key, String value, Duration ttl) {
        KeyValueStore s = store;
        if (s == null) {
            return;
        }
        try {
            if (ttl == null || ttl.isZero() || ttl.isNegative()) {
                s.put(namespace, key, value);
            } else {
                s.put(namespace, key, value, ttl);
            }
        } catch (RuntimeException e) {
            warn("写入", namespace, key, e);
        }
    }

    public Optional<String> get(String namespace, String key) {
        KeyValueStore s = store;
        if (s == null) {
            return Optional.empty();
        }
        try {
            return s.get(namespace, key);
        } catch (RuntimeException e) {
            warn("读取", namespace, key, e);
            return Optional.empty();
        }
    }

    public void delete(String namespace, String key) {
        KeyValueStore s = store;
        if (s == null) {
            return;
        }
        try {
            s.delete(namespace, key);
        } catch (RuntimeException e) {
            warn("删除", namespace, key, e);
        }
    }

    /**
     * 原子自增并返回新值。注意：MySQL 实现的 increment 保留 expire_at，可用于计数累加。
     */
    public long increment(String namespace, String key, long delta) {
        KeyValueStore s = store;
        if (s == null) {
            return 0;
        }
        try {
            return s.increment(namespace, key, delta);
        } catch (RuntimeException e) {
            warn("自增", namespace, key, e);
            return 0;
        }
    }

    public Map<String, String> entries(String namespace) {
        KeyValueStore s = store;
        if (s == null) {
            return Map.of();
        }
        try {
            return s.entries(namespace);
        } catch (RuntimeException e) {
            warn("遍历", namespace, "*", e);
            return Map.of();
        }
    }

    private static void warn(String op, String namespace, String key, Exception e) {
        logger.warn("[持久化] {}失败 namespace={} key={} err={}（已降级为内存态）",
                op, namespace, key, e.getMessage());
    }
}
