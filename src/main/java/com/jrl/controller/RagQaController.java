package com.jrl.controller;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import com.jrl.service.RagQaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/rag")
public class RagQaController {

    private static final Logger logger = LoggerFactory.getLogger(RagQaController.class);

    private final RagQaService ragQaService;

    public RagQaController(RagQaService ragQaService) {
        this.ragQaService = ragQaService;
    }

    @PostMapping("/ask")
    @RateLimit(key = "rag-ask", timeWindow = 60, maxRequests = 30, byTenant = true)
    public Result<String> ask(@RequestParam String question,
                              @RequestParam(required = false) String organId) {
        logger.info("RAG问答 - 问题: {}, 租户: {}", question, organId);
        String answer = (organId != null && !organId.isEmpty())
                ? ragQaService.askWithTenant(question, organId)
                : ragQaService.ask(question);
        return Result.success(answer);
    }
}
