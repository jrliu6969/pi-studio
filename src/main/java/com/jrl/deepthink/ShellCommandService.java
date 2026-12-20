package com.jrl.deepthink;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 可选本地 Shell 命令工具：不依赖 Docker，直接在临时工作目录中执行简短命令。
 *
 * <p>默认关闭（app.shell-tool.enabled=false）。这是“开发者本机便利工具”，不是强安全沙箱：
 * 仅应在可信环境开启；已做危险命令拦截、独立临时目录、超时强制终止（含子进程）、输出截断与长度限制。</p>
 *
 * <p>跨平台：auto 模式在 Windows 用 cmd /c，类 Unix 用 sh -c；可用 app.shell-tool.shell 覆盖。</p>
 */
@Service
public class ShellCommandService {

    private static final Logger logger = LoggerFactory.getLogger(ShellCommandService.class);

    /** 明显破坏性命令片段（小写子串匹配）。这是保守清单而非完整沙箱，仅用于挡住手滑与常见误用。 */
    private static final List<String> BLOCKED = List.of(
            "rm -rf /",
            "rm -rf ~",
            "rm -fr /",
            "rm -fr ~",
            "mkfs",
            "dd if=",
            "shutdown",
            "reboot",
            "halt",
            "poweroff",
            ":(){",
            ":(){ :|:",
            "fork bomb",
            "sudo ",
            "chmod 777 /",
            "chown -r /",
            "format c:",
            "diskpart",
            "del /f /s /q c:\\",
            "rd /s /q c:\\",
            "reg delete",
            "bcdedit",
            "vssadmin delete",
            "net user",
            "| sh",
            "| bash",
            "| zsh");

    @Value("${app.shell-tool.enabled:false}")
    private boolean enabled;

    @Value("${app.shell-tool.shell:auto}")
    private String shell;

    @Value("${app.shell-tool.timeout-seconds:10}")
    private long timeoutSeconds;

    @Value("${app.shell-tool.max-output-chars:4000}")
    private int maxOutputChars;

    @Value("${app.shell-tool.max-command-chars:2000}")
    private int maxCommandChars;

    public boolean isEnabled() {
        return enabled;
    }

    public record CommandResult(boolean success, String output, String error, String command, long elapsedMs) {}

    public CommandResult execute(String command) {
        if (!enabled) {
            return new CommandResult(false, "", "命令工具未启用（设置 SHELL_TOOL_ENABLED=true 可开启）", command, 0);
        }
        if (command == null || command.isBlank()) {
            return new CommandResult(false, "", "命令为空", command, 0);
        }
        String trimmed = command.trim();
        int maxCmd = maxCommandChars > 0 ? maxCommandChars : 2000;
        if (trimmed.length() > maxCmd) {
            return new CommandResult(false, "", "命令过长（超过 " + maxCmd + " 字符）", trimmed, 0);
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (String bad : BLOCKED) {
            if (lower.contains(bad)) {
                return new CommandResult(false, "", "命令包含不允许的操作：" + bad.trim(), trimmed, 0);
            }
        }

        long start = System.currentTimeMillis();
        Path workDir = null;
        Process process = null;
        StringBuilder output = new StringBuilder();
        try {
            workDir = Files.createTempDirectory("pistudio-shell-");
            String[] argv = buildArgv(trimmed);
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.directory(workDir.toFile());
            pb.redirectErrorStream(true);
            process = pb.start();
            Process p = process;
            StringBuilder captured = output;
            int limit = maxOutputChars > 0 ? maxOutputChars : 4000;
            Thread reader = new Thread(
                    () -> {
                        try (InputStream in = p.getInputStream()) {
                            byte[] buf = new byte[1024];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                synchronized (captured) {
                                    int room = limit - captured.length();
                                    if (room > 0) {
                                        captured.append(new String(buf, 0, Math.min(n, room), StandardCharsets.UTF_8));
                                    }
                                }
                            }
                        } catch (IOException ignored) {
                        }
                    },
                    "shell-tool-reader");
            reader.setDaemon(true);
            reader.start();
            long timeout = timeoutSeconds > 0 ? timeoutSeconds : 10;
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                killTree(process);
                process.waitFor(2, TimeUnit.SECONDS);
            }
            reader.join(1000);
            long elapsed = System.currentTimeMillis() - start;
            String text = output.toString().trim();
            if (!finished) {
                return new CommandResult(false, text, "命令执行超时（超过 " + timeout + " 秒）", trimmed, elapsed);
            }
            int exit = process.exitValue();
            if (exit != 0) {
                return new CommandResult(false, text, "命令执行失败（退出码 " + exit + "）", trimmed, elapsed);
            }
            return new CommandResult(true, text, "", trimmed, elapsed);
        } catch (Exception e) {
            logger.warn("[命令工具] 执行失败: {}", e.getMessage());
            return new CommandResult(
                    false,
                    output.toString().trim(),
                    e.getMessage() == null ? "执行失败" : e.getMessage(),
                    trimmed,
                    System.currentTimeMillis() - start);
        } finally {
            if (process != null && process.isAlive()) {
                killTree(process);
            }
            if (workDir != null) {
                try (var walk = Files.walk(workDir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** 终止进程及其所有子进程，避免 shell 派生的后台进程残留。 */
    private static void killTree(Process process) {
        try {
            String descendants =
                    process.descendants().map(ph -> String.valueOf(ph.pid())).collect(Collectors.joining(","));
            if (!descendants.isEmpty()) {
                logger.warn("[命令工具] 超时终止子进程: {}", descendants);
            }
            process.descendants().forEach(ph -> ph.destroyForcibly());
        } catch (RuntimeException ignored) {
            // 某些平台不支持进程句柄枚举，退回仅终止主进程
        }
        process.destroyForcibly();
    }

    private String[] buildArgv(String command) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String s = (shell == null || shell.isBlank() || "auto".equalsIgnoreCase(shell))
                ? (os.contains("win") ? "cmd" : "sh")
                : shell.trim();
        if ("cmd".equalsIgnoreCase(s) || "powershell".equalsIgnoreCase(s) || "pwsh".equalsIgnoreCase(s)) {
            return new String[] {s, "/c", command};
        }
        return new String[] {s, "-c", command};
    }
}
