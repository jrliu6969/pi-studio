package com.jrl.rag2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChineseTokenizerTest {

    private final ChineseTokenizer tokenizer = new ChineseTokenizer();

    @Test
    @DisplayName("词典词整体切分：月季/养护/方法")
    void dictionaryWords() {
        Map<String, Integer> tf = tokenizer.tokenize("月季的养护方法");
        assertTrue(tf.containsKey("月季"));
        assertTrue(tf.containsKey("养护"));
        assertTrue(tf.containsKey("方法"));
        assertFalse(tf.containsKey("的"));
    }

    @Test
    @DisplayName("未登录词回退 bigram，不丢失召回")
    void unknownFallback() {
        Map<String, Integer> tf = tokenizer.tokenize("紫薇花病虫害防治");
        assertTrue(tf.containsKey("紫薇") || tf.containsKey("薇花") || tf.containsKey("病虫害") || tf.containsKey("防治"));
        assertFalse(tf.isEmpty());
    }

    @Test
    @DisplayName("英文数字按词切分并过滤停用词")
    void latinWords() {
        Map<String, Integer> tf = tokenizer.tokenize("RAG v2 API and 2026");
        assertTrue(tf.containsKey("rag"));
        assertTrue(tf.containsKey("v2"));
        assertTrue(tf.containsKey("api"));
        assertTrue(tf.containsKey("2026"));
        assertFalse(tf.containsKey("and"));
    }

    @Test
    @DisplayName("空输入返回空 map")
    void empty() {
        assertTrue(tokenizer.tokenize(null).isEmpty());
        assertTrue(tokenizer.tokenize("").isEmpty());
    }
}
