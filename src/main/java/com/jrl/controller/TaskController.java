package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.deepthink.CodeExecutionService;
import com.jrl.deepthink.ShellCommandService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 任务流工作台的状态端点：只读暴露 Python / Shell 工具是否已启用，供前端提示用户。
 * 任务本身的执行走统一问答 /chat/stream（mode=deep），此处不重复实现任务引擎。
 */
@Tag(name = "任务流", description = "任务流工作台的工具状态")
@RestController
@RequestMapping("/task")
public class TaskController {

    private final CodeExecutionService codeExecutionService;
    private final ShellCommandService shellCommandService;

    public TaskController(CodeExecutionService codeExecutionService,
                          ShellCommandService shellCommandService) {
        this.codeExecutionService = codeExecutionService;
        this.shellCommandService = shellCommandService;
    }

    @GetMapping("/tools")
    @Operation(summary = "获取任务流可用工具状态（只读，不含任何密钥）")
    public Result<Map<String, Object>> tools() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pythonEnabled", codeExecutionService.isEnabled());
        out.put("shellEnabled", shellCommandService.isEnabled());
        return Result.success(out);
    }
}
