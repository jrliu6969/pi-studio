package com.jrl.service;

import com.jrl.common.RecognitionResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 拍照识别服务：按「领域 + 细化分支」调用视觉模型并返回结构化结果。 */
public interface RecognitionService {

    RecognitionResponse recognize(String domain, String branch, MultipartFile file, String question) throws IOException;

    /** 识别领域与细化分支目录。 */
    List<Map<String, Object>> catalog();
}
