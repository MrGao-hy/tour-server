package com.tour.server.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {

    /** 账号：用户名或手机号（前端 UserVo.userName） */
    @NotBlank(message = "账号不能为空")
    private String userName;

    /** 密码明文 */
    @NotBlank(message = "密码不能为空")
    private String password;

    /** 验证码（可选，开启验证码时必填） */
    private String code;

    /** 前端传入的 uuid，用于验证码校验 */
    private String uuid;
}
