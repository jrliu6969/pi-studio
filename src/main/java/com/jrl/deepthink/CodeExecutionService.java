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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 可选本地 Python 代码工具：不依赖 Docker，直接在临时工作目录中执行简短 Python 代码。
 *
 * <p>默认关闭（app.code-tool.enabled=false）。这是“开发者本机便利工具”，不是强安全沙箱：
 * 仅应在可信环境开启；已做基本危险调用拦截、独立临时目录、超时强制终止与输出截断。</p>
 */
@Service
public class CodeExecutionService {

    private static final Logger logger = LoggerFactory.getLogger(CodeExecutionService.class);
    private static final List<String> BLOCKED = List.of(
            "subprocess",
            "os.system",
            "os.popen",
            "shutil.rmtree",
            "socket",
            "urllib",
            "requests",
            "ctypes",
            "__import__",
            "eval(",
            "exec(");

    @Value("${app.code-tool.enabled:false}")
    private boolean enabled;

    @Value("${app.code-tool.python-command:python}")
    private String pythonCommand;

    @Value("${app.code-tool.timeout-seconds:10}")
    private long timeoutSeconds;

    @Value("${app.code-tool.max-output-chars:4000}")
    private int maxOutputChars;

    public boolean isEnabled() {
        return enabled;
    }

    public record CodeResult(boolean success, String output, String error, long elapsedMs) {}

    public CodeResult execute(String code) {
        if (!enabled) {
            return new CodeResult(false, "", "代码工具未启用（设置 CODE_TOOL_ENABLED=true 可开启）", 0);
        }
        if (code == null || code.isBlank()) {
            return new CodeResult(false, "", "代码为空", 0);
        }
        String lower = code.toLowerCase(Locale.ROOT);
        for (String bad : BLOCKED) {
            if (lower.contains(bad)) {
                return new CodeResult(false, "", "代码包含不允许的操作：" + bad, 0);
            }
        }
        long start = System.currentTimeMillis();
        Path workDir = null;
        Process process = null;
        StringBuilder output = new StringBuilder();
        try {
            workDir = Files.createTempDirectory("pistudio-code-");
            ProcessBuilder pb = new ProcessBuilder(pythonCommand, "-I", "-c", code);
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
                    "code-tool-reader");
            reader.setDaemon(true);
            reader.start();
            long timeout = timeoutSeconds > 0 ? timeoutSeconds : 10;
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            reader.join(1000);
            long elapsed = System.currentTimeMillis() - start;
            String text = output.toString().trim();
            if (!finished) {
                return new CodeResult(false, text, "代码执行超时（超过 " + timeout + " 秒）", elapsed);
            }
            int exit = process.exitValue();
            if (exit != 0) {
                return new CodeResult(false, text, "代码执行失败（退出码 " + exit + "）", elapsed);
            }
            return new CodeResult(true, text, "", elapsed);
        } catch (Exception e) {
            logger.warn("[代码工具] 执行失败: {}", e.getMessage());
            return new CodeResult(
                    false,
                    output.toString().trim(),
                    e.getMessage() == null ? "执行失败" : e.getMessage(),
                    System.currentTimeMillis() - start);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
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
}
