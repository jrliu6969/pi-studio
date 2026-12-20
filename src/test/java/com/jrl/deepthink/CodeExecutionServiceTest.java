package com.jrl.deepthink;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class CodeExecutionServiceTest {

    @Test
    @DisplayName("默认关闭时拒绝执行")
    void disabledByDefault() {
        CodeExecutionService service = new CodeExecutionService();
        CodeExecutionService.CodeResult result = service.execute("print(1+1)");
        assertFalse(result.success());
        assertTrue(result.error().contains("未启用"));
    }

    @Test
    @DisplayName("拦截危险调用")
    void blocksDangerousCode() {
        CodeExecutionService service = new CodeExecutionService();
        ReflectionTestUtils.setField(service, "enabled", true);
        CodeExecutionService.CodeResult result = service.execute("import subprocess; subprocess.run(['ls'])");
        assertFalse(result.success());
        assertTrue(result.error().contains("不允许"));
    }
}