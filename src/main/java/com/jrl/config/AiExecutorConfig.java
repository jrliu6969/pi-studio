package com.jrl.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 调用与异步入库专用线程池：避免阻塞 I/O 占用 ForkJoinPool.commonPool，
 * 队列满时快速拒绝而不是无限堆积。
 */
@Configuration
public class AiExecutorConfig {

    @Bean(name = "aiCallExecutor", destroyMethod = "shutdown")
    public ExecutorService aiCallExecutor(
            @Value("${app.ai-executor.core-size:4}") int coreSize,
            @Value("${app.ai-executor.max-size:16}") int maxSize,
            @Value("${app.ai-executor.queue-capacity:100}") int queueCapacity) {
        return newPool("ai-call", coreSize, maxSize, queueCapacity);
    }

    @Bean(name = "ingestExecutor", destroyMethod = "shutdown")
    public ExecutorService ingestExecutor(
            @Value("${app.ingest-executor.core-size:1}") int coreSize,
            @Value("${app.ingest-executor.max-size:2}") int maxSize,
            @Value("${app.ingest-executor.queue-capacity:20}") int queueCapacity) {
        return newPool("ingest", coreSize, maxSize, queueCapacity);
    }

    private static ExecutorService newPool(String prefix, int coreSize, int maxSize, int queueCapacity) {
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, prefix + "-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        int core = Math.max(1, coreSize);
        int max = Math.max(core, maxSize);
        int queue = Math.max(1, queueCapacity);
        return new ThreadPoolExecutor(
                core,
                max,
                60,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(queue),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }
}
