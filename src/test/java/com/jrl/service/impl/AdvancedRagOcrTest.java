package com.jrl.service.impl;

import com.jrl.config.model.ModelOptionsFactory;
import com.jrl.config.model.ModelRouterProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * M5 扫描件检测逻辑测试：验证 isScanned 对空文本层/正常文本的判定。
 * 只测判定分支，不触发真实 PDFBox 渲染或模型 OCR。
 */
class AdvancedRagOcrTest {

    @Mock private ChatClient.Builder builder;
    @Mock private VectorStore vectorStore;
    @Mock private org.springframework.beans.factory.ObjectProvider<com.alibaba.cloud.ai.model.RerankModel> rerankProvider;

    private AdvancedRagServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(rerankProvider.getIfAvailable()).thenReturn(null);
        // 构造函数会链式调用 builder.defaultSystem(...).defaultAdvisors(...).build()；
        // isScanned 不用 chatClient，stub 保证构造过程不 NPE。
        when(builder.defaultSystem(anyString())).thenReturn(builder);
        when(builder.defaultAdvisors(any(org.springframework.ai.chat.client.advisor.api.Advisor[].class)))
                .thenReturn(builder);
        when(builder.build()).thenReturn(mock(ChatClient.class));
        ModelRouterProperties props = new ModelRouterProperties();
        props.setAiProvider("dashscope");
        service = new AdvancedRagServiceImpl(builder, vectorStore, props, rerankProvider,
                new ModelOptionsFactory(props));
    }

    private boolean isScanned(List<Document> docs) {
        return ReflectionTestUtils.invokeMethod(service, "isScanned", docs);
    }

    @Test
    @DisplayName("空列表判定为扫描件")
    void emptyIsScanned() {
        assertTrue(isScanned(List.of()));
    }

    @Test
    @DisplayName("文本层几乎为空判定为扫描件")
    void blankTextIsScanned() {
        assertTrue(isScanned(List.of(new Document("   \n", Map.of()))));
    }

    @Test
    @DisplayName("有实质文本不判定为扫描件")
    void realTextNotScanned() {
        assertFalse(isScanned(List.of(new Document(
                "月季的养护方法：喜阳光充足的环境，勤浇水但避免积水，定期修剪残花促进复花。", Map.of()))));
    }

    @Test
    @DisplayName("多页合计文本达标不触发 OCR")
    void multiPageNotScanned() {
        assertFalse(isScanned(List.of(
                new Document("第一页介绍月季的种植历史与品种分类，内容详实。", Map.of()),
                new Document("第二页讲解浇水施肥与病虫害防治的具体操作步骤。", Map.of()))));
    }
}
