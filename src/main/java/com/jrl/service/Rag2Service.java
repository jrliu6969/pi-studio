package com.jrl.service;

import com.jrl.common.Rag2Response;
import com.jrl.common.StreamResponse;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** RAG 2.0 服务：混合检索 + Query 改写 + 父子切片 + 引用溯源。 */
public interface Rag2Service {

    Rag2Response ask(String question, String organId, List<Map<String, String>> history);

    /** 带资料分类过滤的问答：categories 为空表示不限分类。 */
    Rag2Response ask(String question, String organId, List<Map<String, String>> history,
                     List<String> categories);

    /** 流式问答：先返回 references 帧，再逐段返回 delta 文本帧。 */
    Flux<StreamResponse> askStream(String question, String organId, List<Map<String, String>> history,
                                   List<String> categories);

    /** 父子切片入库，返回父/子切片总数。 */
    int ingest(MultipartFile file, String organId) throws IOException;

    /** 父子切片入库并指定资料分类（为空时归入默认分类“通用”）。 */
    int ingest(MultipartFile file, String organId, String category) throws IOException;

    /** 从向量库重建指定租户（或全部）的 BM25 索引，返回重建文档数。 */
    int reindex(String organId);

    Map<String, Object> status();
}
