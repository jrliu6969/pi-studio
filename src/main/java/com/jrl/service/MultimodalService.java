package com.jrl.service;

import com.jrl.common.FlowerRagResponse;
import com.jrl.common.MultimodalResponse;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** 多模态编排服务：识花联动、通用图片问答、多图诊断。 */
public interface MultimodalService {

    /** M1：识花 → 拿花名检索知识库 → 组合答案。 */
    FlowerRagResponse flowerRag(MultipartFile file, String organId, String extraQuestion) throws IOException;

    /** M2：单图 + 自定义问题 + 场景模板。 */
    MultimodalResponse imageChat(MultipartFile file, String scene, String question) throws IOException;

    /** M3：多图对比 / 病害诊断。 */
    MultimodalResponse diagnose(List<MultipartFile> files, String scene, String question) throws IOException;

    /** 场景模板清单，供前端渲染切换按钮。 */
    List<java.util.Map<String, String>> scenes();
}
