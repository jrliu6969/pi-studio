package com.jrl.service;

import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;

public interface FlowerService {
    String recognizeFlowerByPath(String imagePath, String userQuestion);
    String recognizeFlowerByMultipartFile(MultipartFile file, String userQuestion) throws IOException;

    // 缓存管理方法
    int getCacheSize();
    void clearCache();

    // 运行时状态（供可观测性健康指标使用）
    boolean isCircuitOpen();
    int getConsecutiveFailures();
}