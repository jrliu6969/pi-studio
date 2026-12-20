package com.jrl.agent;

import com.jrl.config.model.ModelRouterProperties;
import com.jrl.service.AdvancedRagService;
import com.jrl.service.FlowerService;
import com.jrl.service.RagQaService;
import com.jrl.util.TenantValidator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

/**
 * Agent 可调用的工具集。用 Spring AI {@code @Tool} 暴露现有后端能力，
 * 让模型在对话中自主决定调用哪一个（工具调用 / Function Calling）。
 *
 * <p>每个工具都：① 记录调用轨迹供前端展示；② 捕获异常转为友好文本，绝不把堆栈抛给模型或前端。</p>
 */
@Component
public class AgentTools {

    private static final Logger logger = LoggerFactory.getLogger(AgentTools.class);

    private final FlowerService flowerService;
    private final RagQaService ragQaService;
    private final AdvancedRagService advancedRagService;
    private final VectorStore vectorStore;
    private final ModelRouterProperties routerProperties;
    private final ToolTraceContext traceContext;

    /** 可选依赖：文档治理注册表，纯单测时未装配，工具会返回友好提示。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jrl.rag2.DocumentRegistry documentRegistry;

    public AgentTools(
            FlowerService flowerService,
            RagQaService ragQaService,
            AdvancedRagService advancedRagService,
            VectorStore vectorStore,
            ModelRouterProperties routerProperties,
            ToolTraceContext traceContext) {
        this.flowerService = flowerService;
        this.ragQaService = ragQaService;
        this.advancedRagService = advancedRagService;
        this.vectorStore = vectorStore;
        this.routerProperties = routerProperties;
        this.traceContext = traceContext;
    }

    @Tool(description = "识别一张本地图片中的花卉品种。当用户提供图片路径并想知道是什么花时使用。返回识别结果或错误说明。")
    public String recognizeFlower(
            @ToolParam(description = "本地图片文件的绝对路径，例如 /path/to/flower.jpg") String imagePath,
            @ToolParam(description = "用户想问的问题，可为空；为空时使用默认问题", required = false) String question) {
        long start = System.currentTimeMillis();
        String args = "imagePath=" + imagePath + ", question=" + question;
        try {
            String result = flowerService.recognizeFlowerByPath(imagePath, question);
            traceContext.record("recognizeFlower", args, result, System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            String msg = "识花失败：" + friendly(e);
            traceContext.record("recognizeFlower", args, msg, System.currentTimeMillis() - start);
            return msg;
        }
    }

    @Tool(description = "在知识库中检索并回答问题（基础模式）。当用户询问知识库里的资料、文档内容、公司知识时使用。")
    public String searchKnowledgeBase(
            @ToolParam(description = "要检索的问题") String question,
            @ToolParam(description = "机构 ID，用于知识隔离；不区分机构的场景可留空", required = false) String organId) {
        long start = System.currentTimeMillis();
        String args = "question=" + question + ", organId=" + organId;
        try {
            String result = (organId == null || organId.isBlank())
                    ? ragQaService.ask(question)
                    : ragQaService.askWithTenant(question, organId);
            if (result == null || result.isBlank()) {
                result = "知识库中没有相关信息";
            }
            traceContext.record("searchKnowledgeBase", args, result, System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            String msg = "知识库检索失败：" + friendly(e);
            traceContext.record("searchKnowledgeBase", args, msg, System.currentTimeMillis() - start);
            return msg;
        }
    }

    @Tool(description = "直接从知识库检索相关文档片段（不生成答案）。当用户想看原始资料、引用来源、文档列表时使用。")
    public String retrieveDocuments(
            @ToolParam(description = "检索关键词或问题") String query,
            @ToolParam(description = "机构 ID，用于知识隔离；可留空", required = false) String organId,
            @ToolParam(description = "返回条数，默认 5", required = false) Integer topK) {
        long start = System.currentTimeMillis();
        String args = "query=" + query + ", organId=" + organId + ", topK=" + topK;
        try {
            var builder = SearchRequest.builder()
                    .query(query)
                    .topK(topK == null || topK <= 0 ? 5 : Math.min(topK, 20))
                    .similarityThreshold(0.35);
            if (organId != null && !organId.isBlank()) {
                String tenant = TenantValidator.validate(organId);
                builder.filterExpression("organId == '" + tenant + "'");
            }
            List<Document> docs = vectorStore.similaritySearch(builder.build());
            String result = (docs == null || docs.isEmpty())
                    ? "未检索到相关文档"
                    : docs.stream()
                            .map(d -> {
                                String name = String.valueOf(d.getMetadata().getOrDefault("filename", "未知文档"));
                                String text = d.getText();
                                return "【" + name + "】" + (text == null ? "" : text);
                            })
                            .collect(Collectors.joining("\n---\n"));
            traceContext.record("retrieveDocuments", args, result, System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            String msg = "文档检索失败：" + friendly(e);
            traceContext.record("retrieveDocuments", args, msg, System.currentTimeMillis() - start);
            return msg;
        }
    }

    @Tool(description = "查询系统运行状态。当用户询问服务是否健康、识花是否可用、当前用的什么模型/供应商、缓存情况、是否熔断时使用。")
    public String getSystemStatus() {
        long start = System.currentTimeMillis();
        try {
            String status = String.format(
                    "当前供应商：%s；聊天模型：%s；视觉模型：%s；向量模型：%s；Rerank：%s；识花缓存条目：%d；熔断中：%s；连续失败：%d",
                    routerProperties.getAiProvider(),
                    routerProperties.getChatModel(),
                    routerProperties.getVisionModel(),
                    routerProperties.getEmbeddingModel(),
                    routerProperties.isRerankEnabled() ? "启用" : "关闭",
                    flowerService.getCacheSize(),
                    flowerService.isCircuitOpen() ? "是" : "否",
                    flowerService.getConsecutiveFailures());
            traceContext.record("getSystemStatus", "", status, System.currentTimeMillis() - start);
            return status;
        } catch (Exception e) {
            String msg = "状态查询失败：" + friendly(e);
            traceContext.record("getSystemStatus", "", msg, System.currentTimeMillis() - start);
            return msg;
        }
    }

    @Tool(description = "统计知识库已入库文档数量与列表。当用户问知识库里有哪些文档、入库了多少篇时使用。")
    public String countDocuments(@ToolParam(description = "机构 ID，用于知识隔离；不区分机构可留空", required = false) String organId) {
        long start = System.currentTimeMillis();
        String args = "organId=" + organId;
        try {
            if (documentRegistry == null) {
                String msg = "文档统计功能未启用（存储注册表未装配）";
                traceContext.record("countDocuments", args, msg, System.currentTimeMillis() - start);
                return msg;
            }
            Map<String, Object> summary = documentRegistry.list(organId, 1, 10);
            StringBuilder sb = new StringBuilder();
            sb.append("知识库共 ").append(summary.get("total")).append(" 篇文档。");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> docs = (List<Map<String, Object>>) summary.get("documents");
            for (Map<String, Object> d : docs) {
                sb.append("\n- ")
                        .append(d.get("filename"))
                        .append("（")
                        .append(d.get("chunkCount"))
                        .append(" 个切片）");
            }
            String result = sb.toString();
            traceContext.record("countDocuments", args, result, System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            String msg = "文档统计失败：" + friendly(e);
            traceContext.record("countDocuments", args, msg, System.currentTimeMillis() - start);
            return msg;
        }
    }

    /** 异常转一行友好文本，不泄漏技术堆栈给模型。 */
    private String friendly(Exception e) {
        logger.warn("[Agent工具] 执行异常: {}", e.getMessage());
        String m = e.getMessage();
        if (m == null || m.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 200 ? m.substring(0, 200) + "…" : m;
    }
}
