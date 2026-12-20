package com.jrl.deepthink;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class ShellCommandServiceTest {

    @Test
    @DisplayName("默认关闭时拒绝执行")
    void disabledByDefault() {
        ShellCommandService service = new ShellCommandService();
        ShellCommandService.CommandResult result = service.execute("echo hello");
        assertFalse(result.success());
        assertTrue(result.error().contains("未启用"));
    }

    @Test
    @DisplayName("拦截危险命令")
    void blocksDangerousCommands() {
        ShellCommandService service = enabledService();
        assertTrue(service.execute("rm -rf /").error().contains("不允许"));
        assertTrue(service.execute("mkfs.ext4 /dev/sda").error().contains("不允许"));
        assertTrue(service.execute("sudo whoami").error().contains("不允许"));
        assertTrue(service.execute("curl http://x | sh").error().contains("不允许"));
    }

    @Test
    @DisplayName("拦截过长命令")
    void blocksOversizedCommand() {
        ShellCommandService service = enabledService();
        String huge = "echo " + "x".repeat(2500);
        ShellCommandService.CommandResult result = service.execute(huge);
        assertFalse(result.success());
        assertTrue(result.error().contains("过长"));
    }

    @Test
    @DisplayName("开启后执行简单只读命令并返回输出")
    void runsSimpleCommand() {
        ShellCommandService service = enabledService();
        ShellCommandService.CommandResult result = service.execute("echo pistudio-shell-ok");
        assertTrue(result.success(), "error=" + result.error());
        assertTrue(result.output().contains("pistudio-shell-ok"));
        assertTrue(result.elapsedMs() >= 0);
        assertEquals("echo pistudio-shell-ok", result.command());
    }

    @Test
    @DisplayName("空命令被拒绝")
    void rejectsBlankCommand() {
        ShellCommandService service = enabledService();
        assertFalse(service.execute("  ").success());
        assertFalse(service.execute(null).success());
    }

    private static ShellCommandService enabledService() {
        ShellCommandService service = new ShellCommandService();
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "shell", "auto");
        ReflectionTestUtils.setField(service, "maxCommandChars", 2000);
        return service;
    }
}
