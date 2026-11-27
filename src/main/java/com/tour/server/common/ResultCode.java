package com.tour.server.common;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 业务错误码
 * 与前端 src/api/request.ts 的 errorCode 列表保持一致：
 * 20001, 30001, 30002, 40001~40005, 40007, 50001
 * 其中 40001 / 40004 会触发前端跳转登录页
 */
@Getter
@AllArgsConstructor
public enum ResultCode {

    SUCCESS(0, "成功"),

    PARAM_ERROR(20001, "参数错误"),
    NOT_FOUND(30001, "资源不存在"),
    DUPLICATE(30002, "数据已存在"),

    UNAUTHORIZED(40001, "未登录或登录已失效"),
    FORBIDDEN(40002, "没有权限访问"),
    TOKEN_EXPIRED(40004, "登录已过期，请重新登录"),
    BAD_CREDENTIALS(40003, "用户名或密码错误"),
    CODE_ERROR(40005, "验证码错误"),
    ACCOUNT_DISABLED(40007, "账号已被禁用"),

    SERVER_ERROR(50001, "服务器内部错误");

    private final int code;
    private final String message;
}
