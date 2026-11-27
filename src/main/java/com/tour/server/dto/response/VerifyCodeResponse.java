package com.tour.server.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图形验证码响应
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VerifyCodeResponse {

    /** 验证码标识，登录时作为 uuid 传回后端校验 */
    private String id;

    /** 验证码图片，完整 data URL：data:image/png;base64,xxx */
    private String image;
}
