package com.jrl.security;

import com.jrl.annotation.RateLimit;
import com.jrl.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 登录态接口。接口路径前缀 /api/auth，便于前端统一挂载与白名单配置。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;
    private final SecurityProperties properties;

    public AuthController(
            AuthenticationManager authenticationManager,
            JwtTokenService jwtTokenService,
            SecurityProperties properties) {
        this.authenticationManager = authenticationManager;
        this.jwtTokenService = jwtTokenService;
        this.properties = properties;
    }

    /** 登录：用户名密码正确后签发 Bearer Token。 */
    @PostMapping("/login")
    @RateLimit(key = "auth-login", timeWindow = 60, maxRequests = 10)
    public Result<LoginResponse> login(@RequestBody(required = false) LoginRequest request) {
        if (request == null
                || request.username() == null
                || request.username().isBlank()
                || request.password() == null
                || request.password().isBlank()) {
            return Result.badRequest("请输入用户名和密码");
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username().trim(), request.password()));
            List<String> roles = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .toList();
            String token = jwtTokenService.createToken(authentication.getName(), roles);
            return Result.success(new LoginResponse(
                    token,
                    "Bearer",
                    jwtTokenService.expiresInSeconds(),
                    authentication.getName(),
                    roles,
                    properties.isEnabled()));
        } catch (BadCredentialsException e) {
            return Result.unauthorized("用户名或密码错误");
        } catch (Exception e) {
            // 账号锁定/凭证不可用等异常：不暴露技术细节
            return Result.error(401, "登录失败，请稍后重试");
        }
    }

    /** 当前登录用户。未登录时返回业务码 401；关闭鉴权时不影响其他业务接口。 */
    @GetMapping("/me")
    public Result<UserInfo> me() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return Result.unauthorized("未登录");
        }
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        return Result.success(new UserInfo(authentication.getName(), roles));
    }

    /** 退出登录：把当前 Token 加入黑名单，使其立即失效。 */
    @PostMapping("/logout")
    public Result<String> logout(HttpServletRequest request) {
        String token = JwtAuthenticationFilter.resolveToken(request);
        if (token != null) {
            jwtTokenService.revoke(token);
        }
        SecurityContextHolder.clearContext();
        return Result.success("已退出登录");
    }

    /** 鉴权模式状态：前端据此显示「强制鉴权 / 已关闭放行」和登录态。始终公开。 */
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean authenticated = authentication != null
                && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getPrincipal());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", properties.isEnabled());
        data.put("mode", properties.isEnabled() ? "ENFORCED" : "PERMISSIVE");
        data.put("authenticated", authenticated);
        data.put("username", authenticated ? authentication.getName() : null);
        data.put("loginEndpoint", "/api/auth/login");
        data.put("tokenHeader", "Authorization: Bearer <token>");
        data.put("tokenExpirationHours", properties.getTokenExpirationHours());
        return Result.success(data);
    }

    public record LoginRequest(String username, String password) {}

    public record LoginResponse(
            String token,
            String tokenType,
            long expiresIn,
            String username,
            List<String> roles,
            boolean securityEnabled) {}

    public record UserInfo(String username, List<String> roles) {}
}
