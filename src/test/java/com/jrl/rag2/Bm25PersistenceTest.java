package com.jrl.rag2;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.store.KeyValueStore;
import com.jrl.store.impl.InMemoryKeyValueStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

class Bm25PersistenceTest {

    @Test
    @DisplayName("快照保存后可在新索引实例上恢复，检索结果一致")
    void saveAndRestore() {
        KeyValueStore store = new InMemoryKeyValueStore();
        Bm25Index source = new Bm25Index();
        source.add("o1", "d1", "月季的养护方法，喜阳光充足。", new Document("月季的养护方法，喜阳光充足。", Map.of("filename", "rose.pdf")));

        Bm25Persistence persistence = new Bm25Persistence(source, store, new ObjectMapper());
        persistence.save("o1");
        assertEquals(1, store.entries("bm25").size());

        Bm25Index restored = new Bm25Index();
        new Bm25Persistence(restored, store, new ObjectMapper()).restore();
        assertEquals(1, restored.size("o1"));
        List<Bm25Index.ScoredDoc> hits = restored.search("o1", "月季养护", 5);
        assertFalse(hits.isEmpty());
        assertEquals("d1", hits.get(0).docId());
        Document doc = restored.document("o1", "d1");
        assertNotNull(doc);
        assertEquals("rose.pdf", doc.getMetadata().get("filename"));
    }

    @Test
    @DisplayName("父切片快照可恢复，且不进入 BM25 检索排序")
    void parentsRestored() {
        KeyValueStore store = new InMemoryKeyValueStore();
        Bm25Index source = new Bm25Index();
        Document parent = Document.builder()
                .id("p1")
                .text("父切片：月季养护全文")
                .metadata(Map.of("filename", "rose.pdf", "chunkLevel", "parent"))
                .build();
        source.addParent("o1", "p1", parent);

        Bm25Persistence persistence = new Bm25Persistence(source, store, new ObjectMapper());
        persistence.save("o1");

        Bm25Index restored = new Bm25Index();
        new Bm25Persistence(restored, store, new ObjectMapper()).restore();
        Document got = restored.parent("o1", "p1");
        assertNotNull(got);
        assertEquals("父切片：月季养护全文", got.getText());
        assertEquals(0, restored.size("o1"), "父切片不应进入 BM25 倒排索引");
    }

    @Test
    @DisplayName("remove 后恢复不会带回已删租户")
    void remove() {
        KeyValueStore store = new InMemoryKeyValueStore();
        Bm25Index source = new Bm25Index();
        source.add("t", "d", "月季养护");
        Bm25Persistence p = new Bm25Persistence(source, store, new ObjectMapper());
        p.save("t");
        p.remove("t");
        assertTrue(store.entries("bm25").isEmpty());
    }
}
