package com.jrl.service;

import com.jrl.common.AiCallException;
import com.jrl.util.AiErrorResolver;
import com.jrl.util.CategoryUtil;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 异步入库：把耗时的解析 / OCR / embedding 放到专用线程池执行，
 * 提交后立即返回 jobId，通过查询接口获取状态与结果。同步入库接口保持不变。
 */
@Service
public class AsyncIngestService {

    private static final Logger logger = LoggerFactory.getLogger(AsyncIngestService.class);
    private static final int MAX_JOBS = 200;

    private final AdvancedRagService advancedRagService;
    private final Rag2Service rag2Service;
    private final ExecutorService ingestExecutor;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    public AsyncIngestService(
            AdvancedRagService advancedRagService,
            Rag2Service rag2Service,
            @Qualifier("ingestExecutor") ExecutorService ingestExecutor) {
        this.advancedRagService = advancedRagService;
        this.rag2Service = rag2Service;
        this.ingestExecutor = ingestExecutor;
    }

    /** 提交异步入库任务。mode=advanced|rag2（默认 advanced）。 */
    public Job submit(MultipartFile file, String organId, String mode) {
        return submit(file, organId, mode, null);
    }

    /** 提交异步入库任务（可指定资料分类）。 */
    public Job submit(MultipartFile file, String organId, String mode, String categoryParam) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        String category = CategoryUtil.normalize(categoryParam);
        String m = (mode == null || mode.isBlank()) ? "advanced" : mode.trim().toLowerCase();
        if (!"advanced".equals(m) && !"rag2".equals(m)) {
            throw new IllegalArgumentException("mode 仅支持 advanced 或 rag2");
        }
        if (organId == null || organId.isBlank()) {
            throw new IllegalArgumentException("organId 不能为空");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("读取上传文件失败");
        }
        MultipartFile copy =
                new InMemoryMultipartFile(file.getName(), file.getOriginalFilename(), file.getContentType(), bytes);
        Job job = new Job(
                UUID.randomUUID().toString().replace("-", "").substring(0, 16),
                m,
                organId,
                category,
                file.getOriginalFilename());
        jobs.put(job.getJobId(), job);
        trimJobs();
        try {
            ingestExecutor.execute(() -> run(job, copy));
        } catch (RejectedExecutionException e) {
            job.fail("入库任务队列已满，请稍后重试");
            throw new AiCallException(503, "入库任务队列已满，请稍后重试");
        }
        return job;
    }

    private void run(Job job, MultipartFile file) {
        job.markRunning();
        try {
            int count = "rag2".equals(job.getMode())
                    ? rag2Service.ingest(file, job.getOrganId(), job.getCategory())
                    : advancedRagService.ingestDocument(file, job.getOrganId(), job.getCategory());
            job.success(count);
            logger.info(
                    "[异步入库] 任务完成 jobId={} mode={} organId={} 切片数={}",
                    job.getJobId(),
                    job.getMode(),
                    job.getOrganId(),
                    count);
        } catch (Exception e) {
            logger.warn(
                    "[异步入库] 任务失败 jobId={} mode={} organId={}: {}",
                    job.getJobId(),
                    job.getMode(),
                    job.getOrganId(),
                    e.getMessage());
            String msg = e.getMessage();
            if (AiErrorResolver.isMissingModelKey(e)) {
                msg = AiErrorResolver.MISSING_API_KEY_HINT;
            } else if (AiErrorResolver.isQdrantUnavailable(e)) {
                msg = AiErrorResolver.QDRANT_UNAVAILABLE_HINT;
            }
            job.fail(msg == null || msg.isBlank() ? e.getClass().getSimpleName() : msg);
        }
    }

    public Job get(String jobId) {
        return jobId == null ? null : jobs.get(jobId);
    }

    public List<Job> list() {
        List<Job> all = new ArrayList<>(jobs.values());
        all.sort(Comparator.comparingLong(Job::getCreatedAt).reversed());
        return all;
    }

    private void trimJobs() {
        if (jobs.size() <= MAX_JOBS) {
            return;
        }
        List<Job> finished = jobs.values().stream()
                .filter(j -> !j.getStatus().equals("QUEUED") && !j.getStatus().equals("RUNNING"))
                .sorted(Comparator.comparingLong(Job::getCreatedAt))
                .toList();
        int toRemove = jobs.size() - MAX_JOBS;
        for (int i = 0; i < finished.size() && i < toRemove; i++) {
            jobs.remove(finished.get(i).getJobId());
        }
    }

    /** 入库任务状态视图。 */
    public static class Job {
        private final String jobId;
        private final String mode;
        private final String organId;
        private final String category;
        private final String filename;
        private final long createdAt = System.currentTimeMillis();
        private volatile String status = "QUEUED";
        private volatile int resultCount;
        private volatile String error;
        private volatile long startedAt;
        private volatile long finishedAt;

        Job(String jobId, String mode, String organId, String category, String filename) {
            this.jobId = jobId;
            this.mode = mode;
            this.organId = organId;
            this.category = category;
            this.filename = filename;
        }

        void markRunning() {
            this.status = "RUNNING";
            this.startedAt = System.currentTimeMillis();
        }

        void success(int count) {
            this.resultCount = count;
            this.status = "SUCCESS";
            this.finishedAt = System.currentTimeMillis();
        }

        void fail(String error) {
            this.error = error;
            this.status = "FAILED";
            this.finishedAt = System.currentTimeMillis();
        }

        public String getJobId() {
            return jobId;
        }

        public String getMode() {
            return mode;
        }

        public String getOrganId() {
            return organId;
        }

        public String getCategory() {
            return category;
        }

        public String getFilename() {
            return filename;
        }

        public String getStatus() {
            return status;
        }

        public int getResultCount() {
            return resultCount;
        }

        public String getError() {
            return error;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public long getStartedAt() {
            return startedAt;
        }

        public long getFinishedAt() {
            return finishedAt;
        }
    }

    /** 请求结束后 MultipartFile 临时文件可能被清理，提交时拷贝到内存再由本类承载。 */
    private static class InMemoryMultipartFile implements MultipartFile {
        private final String name;
        private final String originalFilename;
        private final String contentType;
        private final byte[] bytes;

        InMemoryMultipartFile(String name, String originalFilename, String contentType, byte[] bytes) {
            this.name = name;
            this.originalFilename = originalFilename;
            this.contentType = contentType;
            this.bytes = bytes;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(File dest) throws IOException, IllegalStateException {
            Files.write(dest.toPath(), bytes);
        }
    }
}
