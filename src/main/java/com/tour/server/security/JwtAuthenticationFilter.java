package com.tour.server.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tour.server.common.Result;
import com.tour.server.common.ResultCode;
import com.tour.server.entity.User;
import com.tour.server.mapper.UserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;
    private final UserMapper userMapper;

    @Value("${jwt.header}")
    private String header;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String token = request.getHeader(header);

        if (token != null && !token.isBlank()) {
            try {
                if (!jwtUtil.isValid(token)) {
                    writeError(response, ResultCode.TOKEN_EXPIRED);
                    return;
                }

                String userId = jwtUtil.getUserId(token);
                User user = userMapper.selectById(userId);
                if (user == null) {
                    writeError(response, ResultCode.UNAUTHORIZED);
                    return;
                }
                // 禁用后即使 token 未过期也立即失效
                if (Boolean.FALSE.equals(user.getLoginEnabled())) {
                    writeError(response, ResultCode.ACCOUNT_DISABLED);
                    return;
                }

                LoginUser loginUser = new LoginUser();
                loginUser.setUserId(userId);
                loginUser.setUserName(user.getUserName());
                loginUser.setRoles(jwtUtil.getRoles(token));

                List<GrantedAuthority> authorities = loginUser.getRoles().stream()
                        .map(SimpleGrantedAuthority::new)
                        .map(a -> (GrantedAuthority) a)
                        .toList();
                var auth = new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception e) {
                writeError(response, ResultCode.UNAUTHORIZED);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, ResultCode rc) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(rc)));
    }
}
