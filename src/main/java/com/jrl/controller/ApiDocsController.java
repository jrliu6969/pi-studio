package com.jrl.controller;

import com.jrl.common.Result;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 轻量接口目录：不引入 springdoc（离线环境依赖不可得），以纯 JSON 暴露所有端点，
 * 前端据此渲染接口文档面板。返回结构与 OpenAPI 的"按标签分组"思路一致。
 */
@RestController
public class ApiDocsController {

    @GetMapping("/api-docs")
    public Result<Map<String, Object>> docs() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("title", "PI Studio API");
        root.put("version", "1.0.1");
        root.put("baseUrl", "");
        root.put("note", "所有响应体为 Result<T>{code,message,data,timestamp,traceId}；流式接口为 SSE(text/event-stream)");

        List<Map<String, Object>> groups = new ArrayList<>();
        groups.add(group(
                "识花 Flower",
                ep("GET", "/flower/recognize", "本地路径识花", "path, question?"),
                ep("POST", "/flower/upload", "上传图片识花", "file(MultipartFile), question?"),
                ep("GET", "/flower/health", "识花服务健康", "-"),
                ep("GET", "/flower/cache/stats", "识花缓存条目数", "-"),
                ep("DELETE", "/flower/cache/clear", "清空识花缓存", "-")));
        groups.add(group(
                "拍照识别 Recognition",
                ep("GET", "/recognition/catalog", "识别领域与 30 个细化分支目录", "-"),
                ep("POST", "/recognition/{domain}", "按领域识别（branch 参数可选）", "file, branch?, question?"),
                ep("POST", "/recognition/{domain}/{branch}", "按领域+分支识别（flower|animal|object）", "file, question?")));
        groups.add(group(
                "统一问答 Chat",
                ep(
                        "POST",
                        "/chat/ask",
                        "统一问答（会话自动保存，mode=basic|advanced|rag2|deep）",
                        "sessionId?, question, organId?, mode?, categories?[]"),
                ep(
                        "POST",
                        "/chat/stream",
                        "统一流式问答 SSE（meta/step/references/delta/done/error 事件）",
                        "sessionId?, question, organId?, mode?, categories?[]"),
                ep("GET", "/knowledge/categories", "资料分类列表（问答时选择资料范围）", "organId?"),
                ep("GET", "/conversations", "会话列表", "-"),
                ep("POST", "/conversations", "新建会话", "title?"),
                ep("GET", "/conversations/{id}", "会话详情（含消息与引用）", "id"),
                ep("POST", "/conversations/{id}/title", "重命名会话", "title"),
                ep("DELETE", "/conversations/{id}", "删除会话", "id"),
                ep(
                        "POST",
                        "/feedback",
                        "提交回答反馈（up/down）",
                        "sessionId?, messageId?, question?, answer?, rating, reason?, mode?"),
                ep("GET", "/feedback/stats", "反馈统计", "-"),
                ep("GET", "/feedback/list", "反馈明细", "limit?"),
                ep("POST", "/eval/run", "运行质量评测（命中率/相关性/忠实度/耗时）", "organId?, categories?[], mode?, limit?, cases?[]"),
                ep("GET", "/eval/latest", "最近一次评测报告", "-"),
                ep("GET", "/eval/candidates", "差评转评测候选题", "limit?")));
        groups.add(group("任务流 Task", ep("GET", "/task/tools", "任务流工具状态（Python/Shell 是否启用，只读）", "-")));
        groups.add(group(
                "RAG 问答",
                ep("POST", "/rag/ask", "基础问答（按租户限流）", "question, organId?"),
                ep("POST", "/rag/advanced/ask", "高级 RAG 问答（带引用）", "question, organId?, history[]"),
                ep("POST", "/rag/advanced/ask/stream", "高级 RAG 流式问答 SSE", "question, organId?, history[]"),
                ep("POST", "/rag/advanced/ingest", "上传文档入库", "file, organId"),
                ep("POST", "/rag/ingest/async", "提交异步入库任务", "file, organId, mode?(advanced|rag2)"),
                ep("GET", "/rag/ingest/jobs/{jobId}", "查询入库任务状态", "jobId"),
                ep("GET", "/rag/ingest/jobs", "入库任务列表", "-"),
                ep("DELETE", "/rag/advanced/documents", "删除租户全部文档", "organId")));
        groups.add(group(
                "RAG 2.0",
                ep("POST", "/rag/v2/ask", "混合检索问答（向量+BM25+RRF+父子切片）", "question, organId?, history[]"),
                ep("POST", "/rag/v2/ingest", "父子切片入库", "file, organId"),
                ep("POST", "/rag/v2/reindex", "重建 BM25 索引", "organId?"),
                ep("GET", "/rag/v2/status", "RAG2 能力状态", "-")));
        groups.add(group(
                "AI Agent",
                ep("POST", "/agent/chat", "智能助手对话（含工具轨迹）", "question, history[]"),
                ep("POST", "/agent/chat/stream", "智能助手流式对话 SSE", "question, history[]"),
                ep("GET", "/agent/status", "Agent 开关状态", "-")));
        groups.add(group(
                "多模态 Multimodal",
                ep("POST", "/multimodal/flower-rag", "识花联动知识库（品种+养护+毒性+引用）", "file, organId?, question?"),
                ep("POST", "/multimodal/image-chat", "通用图片问答", "file, scene?, question?"),
                ep("POST", "/multimodal/diagnose", "多图对比/病害诊断（最多6张）", "files[], scene?, question?"),
                ep("GET", "/multimodal/scenes", "视觉场景模板清单", "-")));
        groups.add(group(
                "登录鉴权 Security",
                ep("POST", "/api/auth/login", "登录并签发 Bearer Token", "username, password"),
                ep("GET", "/api/auth/me", "当前登录用户", "Authorization: Bearer <token>"),
                ep("POST", "/api/auth/logout", "退出登录并使 Token 失效", "Authorization: Bearer <token>"),
                ep("GET", "/api/auth/status", "鉴权模式与登录态（公开）", "-"),
                ep("GET", "/api/auth/users", "用户列表", "Authorization: Bearer <token>"),
                ep("POST", "/api/auth/users", "创建用户（需 ADMIN）", "username, password, roles[]"),
                ep("DELETE", "/api/auth/users", "删除用户（需 ADMIN）", "username")));
        groups.add(group(
                "可观测与运维",
                ep("GET", "/system/readiness", "首次使用就绪状态（模型 Key/存储/文档数，公开只读）", "-"),
                ep("GET", "/usage/today", "今日额度统计", "-"),
                ep("GET", "/usage/status", "额度告警状态", "-"),
                ep("DELETE", "/usage/reset", "重置今日统计", "-"),
                ep("GET", "/cache/stats", "缓存命中率统计", "-"),
                ep("DELETE", "/cache/clear", "清空全部缓存", "-"),
                ep("GET", "/actuator/health", "组件健康明细", "-"),
                ep("GET", "/actuator/metrics", "Micrometer 指标", "-"),
                ep("GET", "/api-docs", "本接口目录", "-")));

        root.put("groups", groups);
        return Result.success(root);
    }

    private Map<String, Object> group(String name, Map<String, Object>... endpoints) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("name", name);
        g.put("endpoints", List.of(endpoints));
        return g;
    }

    private Map<String, Object> ep(String method, String path, String desc, String params) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("method", method);
        e.put("path", path);
        e.put("description", desc);
        e.put("params", params);
        return e;
    }
}
