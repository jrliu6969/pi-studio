package com.jrl.config;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.net.ServerSocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;

/** Qdrant 端口预探测纯单测：不依赖真实 Qdrant，也不调用 gRPC。 */
class QdrantConnectivityTest {

    private static QdrantConnectivity connectivity(int port) {
        QdrantVectorStoreProperties props = new QdrantVectorStoreProperties();
        props.setHost("127.0.0.1");
        props.setPort(port);
        return new QdrantConnectivity(props);
    }

    @Test
    @DisplayName("端口可连通时判定为在线，endpoint 返回 host:port")
    void reachableWhenPortOpen() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            QdrantConnectivity c = connectivity(server.getLocalPort());
            assertTrue(c.isReachable());
            assertEquals("127.0.0.1:" + server.getLocalPort(), c.endpoint());
        }
    }

    @Test
    @DisplayName("端口未监听时判定为离线且不抛异常")
    void unreachableWhenPortClosed() throws Exception {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            closedPort = server.getLocalPort();
        }
        QdrantConnectivity c = connectivity(closedPort);
        assertFalse(c.isReachable());
    }

    @Test
    @DisplayName("host 带协议前缀时也能提取主机名探测")
    void normalizesSchemeHost() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            QdrantVectorStoreProperties props = new QdrantVectorStoreProperties();
            props.setHost("http://127.0.0.1");
            props.setPort(server.getLocalPort());
            assertTrue(new QdrantConnectivity(props).isReachable());
        }
    }
}
