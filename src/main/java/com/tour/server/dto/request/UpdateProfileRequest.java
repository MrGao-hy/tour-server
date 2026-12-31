package com.tour.server.dto.request;

import lombok.Data;

/**
 * 个人资料编辑请求（POST /api/user/editInfo）。
 * 白名单字段：凭据/登录态/avatarFileId 等敏感字段不在此列，天然无法通过该接口篡改；
 * 字段传 null 表示不更新（沿用 updateById 忽略 null 的部分更新语义）。
 */
@Data
public class UpdateProfileRequest {
    private String name;
    private String phone;
    private String phoneBackup;
    private String douyinId;
    private String email;
    private String idCard;
    private String signature;
    private String sex;
    /** 生日，格式 yyyy-MM-dd；与注册接口一致用字符串接收，非法格式忽略 */
    private String birthDate;
    private String school;
    private String education;
    private String major;
    private String constellation;
    private String address;
    private String province;
    private String city;
    private String counties;
}
