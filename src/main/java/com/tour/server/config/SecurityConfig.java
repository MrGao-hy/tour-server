package com.tour.server.config;

import com.tour.server.common.Result;
import com.tour.server.common.ResultCode;
import com.tour.server.security.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;
    private final ObjectMapper objectMapper;

    /**
     * 允许的跨域来源，逗号分隔（见 application.yml cors.allowed-origins）。
     * 未配置：放行任意源但不允许凭据（token 走 Authorization 头，本就不依赖 cookie）；
     * 配置具体列表：收紧为白名单并允许凭据。
     */
    @Value("${cors.allowed-origins:}")
    private String allowedOrigins;

    /**
     * 图片/视频文件读取请求完全绕过安全链：<img>/<video> 标签无法携带 Authorization 头，
     * 且 MinIO 文件本身是公开读的。仅限 GET/HEAD 读方法，
     * /file/upload/** 等写操作仍走安全链 JWT 认证。
     */
    @Bean
    public org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer webSecurityCustomizer() {
        return web -> web.ignoring().requestMatchers(
                new org.springframework.security.web.util.matcher.AntPathRequestMatcher("/file/**", HttpMethod.GET.name()),
                new org.springframework.security.web.util.matcher.AntPathRequestMatcher("/file/**", HttpMethod.HEAD.name()));
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // 登录、注册、验证码放行
                .requestMatchers("/user/login", "/user/register", "/user/login/verifyCode").permitAll()
                // 文件读取放行（图片/视频 <img>/<video> 无法携带 Authorization 头），仅限 GET/HEAD
                .requestMatchers(new org.springframework.security.web.util.matcher.AntPathRequestMatcher("/file/**", HttpMethod.GET.name()),
                                 new org.springframework.security.web.util.matcher.AntPathRequestMatcher("/file/**", HttpMethod.HEAD.name())).permitAll()
                .requestMatchers(new org.springframework.security.web.util.matcher.AntPathRequestMatcher("/daily/share/file/**")).permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                // 其余全部需要认证
                .anyRequest().authenticated()
            )
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> {
                    res.setStatus(200);
                    res.setContentType("application/json;charset=UTF-8");
                    res.getWriter().write(objectMapper.writeValueAsString(Result.fail(ResultCode.UNAUTHORIZED)));
                })
                .accessDeniedHandler((req, res, ex) -> {
                    res.setStatus(200);
                    res.setContentType("application/json;charset=UTF-8");
                    res.getWriter().write(objectMapper.writeValueAsString(Result.fail(ResultCode.FORBIDDEN)));
                })
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            // 未配置具体来源：任意源可访问但不携带凭据
            config.setAllowedOriginPatterns(List.of("*"));
            config.setAllowCredentials(false);
        } else {
            // 白名单模式：仅列表内来源可访问，且允许凭据
            config.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList());
            config.setAllowCredentials(true);
        }
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
