package com.jrl.config;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;
import org.springframework.stereotype.Component;

/**
 * Qdrant 端口可达性快速探测。
 *
 * <p>启动期先用一次 500ms TCP 探测判断向量库是否在线：离线时只打印一行中文 WARN，
 * 不再调用 gRPC 客户端触发整段 ERROR 堆栈，让首次启动日志保持干净、可读。</p>
 */
@Component
public class QdrantConnectivity {

    private static final int PROBE_TIMEOUT_MS = 500;
    private static final long CACHE_TTL_MS = 3000;

    private final QdrantVectorStoreProperties properties;
    private volatile Boolean cached;
    private volatile long checkedAt;

    public QdrantConnectivity(QdrantVectorStoreProperties properties) {
        this.properties = properties;
    }

    /** 形如 localhost:6334，用于日志与提示。 */
    public String endpoint() {
        return properties.getHost() + ":" + properties.getPort();
    }

    /** 短时间内复用探测结果，避免启动自检与初始化器重复连接。 */
    public boolean isReachable() {
        long now = System.currentTimeMillis();
        Boolean last = cached;
        if (last != null && now - checkedAt < CACHE_TTL_MS) {
            return last;
        }
        boolean reachable = probe(properties.getHost(), properties.getPort());
        cached = reachable;
        checkedAt = now;
        return reachable;
    }

    private static boolean probe(String configuredHost, int port) {
        String host = normalizeHost(configuredHost);
        if (host == null || host.isBlank()) {
            return false;
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), PROBE_TIMEOUT_MS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 兼容 host 写成 http://host:port 的情况，仅取主机名。 */
    private static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String value = host.trim();
        if (value.startsWith("http://") || value.startsWith("https://")) {
            try {
                return URI.create(value).getHost();
            } catch (IllegalArgumentException ignored) {
                return value;
            }
        }
        return value;
    }
}
