package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.feedback.FeedbackRecord;
import com.jrl.feedback.FeedbackService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 回答反馈：提交点赞/点踩，查看反馈统计与明细。 */
@RestController
@RequestMapping("/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping
    @RateLimit(key = "feedback", timeWindow = 60, maxRequests = 60)
    public Result<FeedbackRecord> submit(@RequestBody FeedbackRecord request) {
        return Result.success(feedbackService.submit(request));
    }

    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        return Result.success(feedbackService.stats());
    }

    @GetMapping("/list")
    public Result<List<FeedbackRecord>> list(@RequestParam(defaultValue = "50") int limit) {
        return Result.success(feedbackService.list(limit));
    }
}
