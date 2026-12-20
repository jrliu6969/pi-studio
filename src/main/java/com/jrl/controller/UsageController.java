package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.observability.AiUsageMeter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 应用侧额度统计端点：给前端展示今日调用量、预算占用与告警状态。 */
@RestController
@RequestMapping("/usage")
public class UsageController {

    @Autowired
    private AiUsageMeter usageMeter;

    @GetMapping("/today")
    public Result<AiUsageMeter.UsageSnapshot> today() {
        return Result.success(usageMeter.getTodaySnapshot());
    }

    @GetMapping("/status")
    public Result<AiUsageMeter.UsageSnapshot> status() {
        return Result.success(usageMeter.getTodaySnapshot());
    }

    @DeleteMapping("/reset")
    public Result<String> reset() {
        usageMeter.resetToday();
        return Result.success("今日统计已重置");
    }
}
