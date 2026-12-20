package com.jrl.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 从 Authorization: Bearer &lt;token&gt; 解析登录态并写入 SecurityContext。
 *
 * <p>两条路径的行为故意不同：
 * <ul>
 *   <li>默认放行模式（enabled=false）：Token 有效则识别出当前用户供前端展示；无效则静默忽略，
 *       绝不阻断任何业务接口；</li>
 *   <li>强制鉴权模式（enabled=true）：无效 Token 直接返回 401，让前端及时刷新登录态。</li>
 * </ul>
 *
 * <p>本类不标注 {@code @Component}，由 SecurityConfig 手动 new 后加入过滤链，
 * 避免被 Servlet 容器自动注册为普通过滤器而执行两次。
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTHORIZATION_HEADER = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenService jwtTokenService;
    private final SecurityProperties properties;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(JwtTokenService jwtTokenService,
                                   SecurityProperties properties,
                                   ObjectMapper objectMapper) {
        this.jwtTokenService = jwtTokenService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                JwtTokenService.JwtClaims claims = jwtTokenService.verify(token);
                List<SimpleGrantedAuthority> authorities = claims.roles().stream()
                        .map(SimpleGrantedAuthority::new)
                        .toList();
                User principal = new User(claims.subject(), "", authorities);
                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(principal, token, authorities);
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (JwtTokenService.JwtTokenException e) {
                // 无效 Token 在放行模式下当作匿名，在强制鉴权模式下立即 401
                if (properties.isEnabled()) {
                    SecurityResponses.writeError(response, objectMapper, HttpStatus.UNAUTHORIZED, e.getMessage());
                    return;
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    /** 供登录接口复用：从请求头提取 Bearer Token。 */
    public static String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(AUTHORIZATION_HEADER);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            return token.isEmpty() ? null : token;
        }
        return null;
    }
}
