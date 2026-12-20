package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.eval.EvalCase;
import com.jrl.eval.EvalReport;
import com.jrl.eval.EvalRequest;
import com.jrl.eval.EvalService;
import com.jrl.feedback.FeedbackRecord;
import com.jrl.feedback.FeedbackService;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 质量评测：用内置或自定义题目跑真实问答链路，查看命中率/相关性/忠实度/耗时。 */
@RestController
@RequestMapping("/eval")
public class EvalController {

    private final EvalService evalService;
    private final FeedbackService feedbackService;

    public EvalController(EvalService evalService, FeedbackService feedbackService) {
        this.evalService = evalService;
        this.feedbackService = feedbackService;
    }

    @PostMapping("/run")
    @RateLimit(key = "eval-run", timeWindow = 60, maxRequests = 3)
    public Result<EvalReport> run(@RequestBody(required = false) EvalRequest request) {
        return Result.success(evalService.run(request == null ? new EvalRequest() : request));
    }

    @GetMapping("/latest")
    public Result<EvalReport> latest() {
        return Result.success(evalService.latest());
    }

    /** 把用户点踩的问题转成评测候选题，便于把真实反馈沉淀为回归评测集。 */
    @GetMapping("/candidates")
    public Result<List<EvalCase>> candidates(@RequestParam(defaultValue = "20") int limit) {
        List<EvalCase> out = new ArrayList<>();
        for (FeedbackRecord f : feedbackService.list(limit)) {
            if ("down".equals(f.getRating())
                    && f.getQuestion() != null
                    && !f.getQuestion().isBlank()) {
                out.add(new EvalCase(null, f.getQuestion().trim(), null));
            }
        }
        return Result.success(out);
    }
}
