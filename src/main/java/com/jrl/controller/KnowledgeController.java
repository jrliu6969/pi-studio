package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.rag2.DocumentRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 知识库资料分类：列出所有资料分类及文档/切片数量，供问答时选择资料范围。 */
@RestController
@RequestMapping("/knowledge")
public class KnowledgeController {

    private final DocumentRegistry documentRegistry;

    public KnowledgeController(DocumentRegistry documentRegistry) {
        this.documentRegistry = documentRegistry;
    }

    @GetMapping("/categories")
    public Result<Map<String, Object>> categories(@RequestParam(required = false) String organId) {
        List<Map<String, Object>> categories = documentRegistry.categories(organId);
        int totalDocs = categories.stream()
                .mapToInt(m -> m.get("documents") instanceof Number n ? n.intValue() : 0)
                .sum();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("categories", categories);
        data.put("totalDocuments", totalDocs);
        return Result.success(data);
    }
}
