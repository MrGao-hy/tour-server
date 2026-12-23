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

    /** 验证码值（登录必填，缺失或错误统一返回 40005，不走 @NotBlank 以保持错误码语义） */
    private String code;

    /** 验证码 id（登录必填，获取验证码接口返回的 id） */
    private String uuid;
}
