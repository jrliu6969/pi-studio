package com.jrl.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jrl.common.FlowerProfile;
import com.jrl.config.model.ModelOptionsFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import static org.mockito.Mockito.mock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FlowerProfileServiceTest {

    private FlowerProfileService service() {
        return new FlowerProfileService(ChatClient.builder(mock(ChatModel.class)), null, new ObjectMapper());
    }

    @Test
    @DisplayName("解析纯 JSON")
    void parseJson() {
        FlowerProfile p = service().parse("""
                {"name":"月季","latinName":"Rosa chinensis","family":"蔷薇科","toxicity":"无毒",
                 "difficulty":"中等","bloomSeason":"春夏","careTips":["充足光照","勤修剪"],"summary":"常见观赏花"}
                """);
        assertNotNull(p);
        assertEquals("月季", p.name());
        assertEquals("Rosa chinensis", p.latinName());
        assertEquals(List.of("充足光照", "勤修剪"), p.careTips());
    }

    @Test
    @DisplayName("容忍 markdown 代码块")
    void parseMarkdown() {
        FlowerProfile p = service().parse("```json\n{\"name\":\"玫瑰\",\"careTips\":[],\"summary\":\"x\"}\n```");
        assertNotNull(p);
        assertEquals("玫瑰", p.name());
    }

    @Test
    @DisplayName("非法输出返回 null 以便降级")
    void parseInvalid() {
        assertNull(service().parse("这不是 JSON"));
        assertNull(service().parse(null));
    }
}
