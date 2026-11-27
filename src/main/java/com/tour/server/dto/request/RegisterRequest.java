package com.tour.server.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RegisterRequest {

    @NotBlank(message = "用户名不能为空")
    private String userName;

    @NotBlank(message = "密码不能为空")
    private String password;

    private String name;
    private String phone;
    private String email;
    private String idCard;
    private String signature;
    private String sex;
    private String birthDate;
    private String school;
    private String education;
    private String major;
    private String constellation;
    private String address;
    private String province;
    private String city;
    private String counties;
    private String douyinId;
}
