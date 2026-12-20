package com.jrl.rag2;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** BM25 索引纯单元测试：中文 bigram、租户隔离、排序、停用词。 */
class Bm25IndexTest {

    private Bm25Index index;

    @BeforeEach
    void setUp() {
        index = new Bm25Index();
    }

    @Test
    @DisplayName("中文 bigram 分词：拆出相邻两字并去停用词")
    void tokenizeChinese() {
        Map<String, Integer> tf = index.tokenize("月季的养护方法");
        assertTrue(tf.containsKey("月季"), "相邻两字应组成 bigram");
        assertTrue(tf.containsKey("养护"), "相邻两字应组成 bigram");
        assertFalse(tf.containsKey("的"), "单字停用词应被过滤");
    }

    @Test
    @DisplayName("BM25 检索：命中文档排在无关文档前")
    void ranksRelevant() {
        index.add("o1", "d1", "月季的养护方法，喜阳光充足，勤浇水。");
        index.add("o1", "d2", "报销流程与发票规范说明。");
        List<Bm25Index.ScoredDoc> hits = index.search("o1", "月季养护", 5);
        assertFalse(hits.isEmpty());
        assertEquals("d1", hits.get(0).docId());
        assertTrue(hits.get(0).score() > 0);
    }

    @Test
    @DisplayName("租户隔离：o1 索引查不到 o2 文档")
    void tenantIsolation() {
        index.add("o1", "d1", "月季养护方法");
        assertTrue(index.search("o2", "月季", 5).isEmpty());
        assertEquals(1, index.size("o1"));
    }

    @Test
    @DisplayName("未命中词返回空，清空后返回空")
    void emptyCases() {
        index.add("o1", "d1", "月季养护");
        assertTrue(index.search("o1", "zzz不存在的词qqq", 5).isEmpty());
        index.clear("o1");
        assertTrue(index.search("o1", "月季", 5).isEmpty());
    }
}
