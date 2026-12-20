package com.jrl.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 装配。
 *
 * <p>默认（app.security.enabled=false）：所有接口 permitAll，行为与引入安全框架前完全一致；
 * 显式开启后：仅登录 / 状态 / 健康检查 / 静态页面白名单放行，其余接口要求 Bearer Token。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    private static final Logger logger = LoggerFactory.getLogger(SecurityConfig.class);

    /** 强制鉴权时也始终放行的路径。登录前必须能访问 status 与 login。 */
    private static final String[] PUBLIC_PATHS = {
            "/", "/index.html", "/favicon.ico", "/api/auth/login", "/api/auth/status",
            "/actuator/health", "/actuator/health/**", "/actuator/info",
            "/flower/health", "/health", "/api-docs", "/system/readiness",
            "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
            "/assets/**", "/css/**", "/js/**", "/static/**", "/webjars/**"
    };

    private final SecurityProperties properties;
    private final ObjectMapper objectMapper;

    public SecurityConfig(SecurityProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void logMode() {
        if (properties.isEnabled()) {
            if (properties.isStrict()) {
                if ("admin123".equals(properties.getPassword())) {
                    throw new IllegalStateException("SECURITY_STRICT=true 时 SECURITY_PASSWORD 不能使用默认值 admin123");
                }
                String secret = properties.getJwtSecret();
                if (secret == null || secret.startsWith("pi-studio-dev-secret") || secret.length() < 32) {
                    throw new IllegalStateException("SECURITY_STRICT=true 时 SECURITY_JWT_SECRET 必须为至少 32 字节的随机串");
                }
            }
            logger.info("[安全] 鉴权已开启：白名单外接口需 Authorization: Bearer <token>，账号 {}（密码可用 SECURITY_PASSWORD 覆盖）",
                    properties.getUser());
        } else {
            logger.warn("[安全] 鉴权当前关闭：所有接口放行，服务监听所有网卡时同网段任何人都可访问并消耗模型额度！"
                    + "仅本机可信环境可直接使用；对外提供服务前请设置 SECURITY_ENABLED=true 并配置强密码与 JWT 密钥。");
        }
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 多用户账号：基于存储抽象层（MySQL）；密码 BCrypt。 */
    @Bean
    public UserDetailsService userDetailsService(com.jrl.auth.UserStore userStore) {
        return username -> userStore.find(username)
                .map(account -> User.withUsername(account.username())
                        .password(account.passwordHash())
                        .roles(account.roles().stream()
                                .map(role -> role.replaceFirst("^ROLE_", ""))
                                .toArray(String[]::new))
                        .disabled(!account.enabled())
                        .build())
                .orElseThrow(() -> new org.springframework.security.core.userdetails.UsernameNotFoundException(
                        "用户不存在: " + username));
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = properties.getAllowedOrigins();
        if (origins != null) {
            origins = origins.stream().filter(o -> o != null && !o.isBlank()).toList();
        }
        if (origins == null || origins.isEmpty()) {
            origins = List.of("http://localhost:*", "http://127.0.0.1:*");
        }
        config.setAllowedOriginPatterns(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Trace-Id", "Authorization"));
        config.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtTokenService jwtTokenService) throws Exception {

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(cache -> cache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, authException) ->
                                SecurityResponses.writeError(response, objectMapper, HttpStatus.UNAUTHORIZED,
                                        "请先登录：本接口需要有效的 Bearer Token"))
                        .accessDeniedHandler((request, response, deniedException) ->
                                SecurityResponses.writeError(response, objectMapper, HttpStatus.FORBIDDEN,
                                        "没有权限访问该资源")));

        if (properties.isEnabled()) {
            http.authorizeHttpRequests(auth -> auth
                    .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                    .requestMatchers(PUBLIC_PATHS).permitAll()
                    .anyRequest().authenticated());
        } else {
            // 关键：即使引入 Spring Security，也显式放行全部请求，保证零侵入升级
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        }

        http.addFilterBefore(
                new JwtAuthenticationFilter(jwtTokenService, properties, objectMapper),
                UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
