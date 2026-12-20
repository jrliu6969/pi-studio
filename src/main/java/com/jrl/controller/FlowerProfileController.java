package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.FlowerProfile;
import com.jrl.common.Result;
import com.jrl.service.FlowerProfileService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 花卉百科卡片与语音能力状态。 */
@RestController
@RequestMapping("/profile")
public class FlowerProfileController {

    private final FlowerProfileService service;

    public FlowerProfileController(FlowerProfileService service) {
        this.service = service;
    }

    /** 根据花名生成结构化百科卡片（会消耗一次文本模型调用）。 */
    @GetMapping("/flower")
    @RateLimit(key = "flower-profile", timeWindow = 60, maxRequests = 10)
    public Result<FlowerProfile> profile(@RequestParam String name) {
        try {
            return Result.success(service.profile(name));
        } catch (IllegalArgumentException e) {
            return Result.badRequest(e.getMessage());
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    /** 语音能力配置：浏览器 Web Speech API 状态提示；后端 ASR/TTS 可后续接入。 */
    @GetMapping("/speech/status")
    public Result<Map<String, Object>> speechStatus() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("browserAsr", "Web Speech API（Chrome/Edge 支持，音频不上传）");
        data.put("browserTts", "SpeechSynthesis（Chrome/Edge 支持，零模型成本）");
        data.put("serverAsr", false);
        data.put("serverTts", false);
        data.put("note", "当前使用浏览器语音能力，无需 API Key；服务端 ASR/TTS 未启用");
        return Result.success(data);
    }
}
