package com.jrl.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.jrl.FlowApplication;
import com.jrl.cache.ImageCache;
import com.jrl.service.FlowerService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

/**
 * 真实模型集成测试（默认由 surefire 排除，需 -Dgroups=integration 显式启用）。
 *
 * <p>有真实 DASHSCOPE_API_KEY 时验证识花调用链与缓存行为；
 * 无 Key 时仍验证"不崩溃、返回清晰错误、失败不入缓存"的降级语义。
 */
@Tag("integration")
@SpringBootTest(classes = FlowApplication.class)
@ActiveProfiles("test")
public class FlowerServiceTest {

    @Autowired
    private FlowerService flowerService;

    @Autowired
    private ImageCache imageCache;

    private static MockMultipartFile image() throws Exception {
        BufferedImage img = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 400, 300);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return new MockMultipartFile("file", "flower.png", "image/png", baos.toByteArray());
    }

    private static boolean hasRealKey() {
        String key = System.getenv("DASHSCOPE_API_KEY");
        return key != null && !key.isBlank() && !key.startsWith("sk-placeholder");
    }

    @Test
    public void recognizeWithCache() throws Exception {
        imageCache.clear();
        MockMultipartFile file = image();

        String first = flowerService.recognizeFlowerByMultipartFile(file, "这是什么花？");
        assertNotNull(first);
        assertFalse(first.isBlank());

        if (hasRealKey()) {
            // 有 Key：成功结果应入缓存
            assertTrue(imageCache.size() > 0, "有真实 Key 时成功结果应缓存");
            String second = flowerService.recognizeFlowerByMultipartFile(file, "这是什么花？");
            assertEquals(first, second, "缓存命中结果应一致");
        } else {
            // 无 Key：必须返回人话错误且失败不入缓存
            assertFalse(imageCache.size() > 0, "失败结果不应入缓存");
            assertTrue(
                    first.contains("401")
                            || first.contains("Key")
                            || first.contains("权限")
                            || first.contains("配置")
                            || first.contains("暂时"),
                    "应返回清晰的错误说明");
        }
    }

    @Test
    public void emptyFileRejected() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);
        String result = flowerService.recognizeFlowerByMultipartFile(empty, null);
        assertNotNull(result);
        assertTrue(result.contains("请选择") || result.contains("无法解析") || result.contains("空"));
    }

    @Test
    public void invalidFormatRejected() throws Exception {
        MockMultipartFile text = new MockMultipartFile("file", "a.txt", "text/plain", "不是图片".getBytes());
        String result = flowerService.recognizeFlowerByMultipartFile(text, null);
        assertNotNull(result);
        assertTrue(result.contains("只支持") || result.contains("无法解析") || result.contains("图片"));
    }

    @Test
    public void clearCache() {
        imageCache.clear();
        assertEquals(0, flowerService.getCacheSize());
        assertNotNull(flowerService.getCacheSize());
    }
}
