package com.jrl.controller;

import com.jrl.common.Result;
import com.jrl.deepthink.CodeExecutionService;
import com.jrl.deepthink.ShellCommandService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskControllerTest {

    @Test
    @DisplayName("工具状态端点返回 Python 与 Shell 的启用状态")
    void toolsStatus() {
        CodeExecutionService code = mock(CodeExecutionService.class);
        ShellCommandService shell = mock(ShellCommandService.class);
        when(code.isEnabled()).thenReturn(true);
        when(shell.isEnabled()).thenReturn(false);

        TaskController controller = new TaskController(code, shell);
        Result<Map<String, Object>> result = controller.tools();

        assertEquals(200, result.getCode());
        assertEquals(true, result.getData().get("pythonEnabled"));
        assertEquals(false, result.getData().get("shellEnabled"));
    }
}
