package com.tour.server.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class LoginResponse {
    /** JWT token，前端存在 cookie 里，请求时放在 Authorization header */
    private String token;
}
