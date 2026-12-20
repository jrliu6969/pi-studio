package com.jrl.service;

import com.jrl.common.AnswerResponse;
import com.jrl.common.StreamResponse;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface AdvancedRagService {

    AnswerResponse askWithOrgan(String question, String organId, List<Map<String, String>> history);

    /** 带资料分类过滤的问答：categories 为空表示不限分类。 */
    AnswerResponse askWithOrgan(String question, String organId, List<Map<String, String>> history,
                                List<String> categories);

    AnswerResponse askWithOrgan(String question, String organId);

    Flux<StreamResponse> askWithOrganStream(String question, String organId, List<Map<String, String>> history);

    /** 带资料分类过滤的流式问答。 */
    Flux<StreamResponse> askWithOrganStream(String question, String organId,
                                            List<Map<String, String>> history, List<String> categories);

    int ingestDocument(MultipartFile file, String organId) throws IOException;

    /** 上传文档入库并指定资料分类（为空时归入默认分类“通用”）。 */
    int ingestDocument(MultipartFile file, String organId, String category) throws IOException;

    void deleteDocuments(String organId);

    /** 清理某租户的切片去重指纹，避免单篇删除后重新上传同一文档被误判为重复而跳过。 */
    void clearEmbeddingDedupe(String organId);

    /** 按分类清理切片去重指纹。 */
    void clearEmbeddingDedupe(String organId, String category);
}
