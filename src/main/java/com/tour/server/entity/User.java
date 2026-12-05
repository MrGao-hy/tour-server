package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("d_users")
public class User {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    private String userName;
    private String name;
    private String idCard;
    private String password;
    private String salt;
    private String phone;
    private String phoneBackup;
    private String email;
    private String signature;
    private LocalDate birthDate;
    private String sex;
    private String school;
    private String education;
    private String major;
    private String constellation;
    private String address;
    private String province;
    private String city;
    private String counties;
    private String avatarFileId;
    private String douyinId;
    /** 是否允许登录：true-允许，false-禁止（对应 d_users.login_enabled） */
    private Boolean loginEnabled;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;

    /** 非表字段：角色列表 */
    @TableField(exist = false)
    private List<Role> roles;

    /** 非表字段：头像地址 */
    @TableField(exist = false)
    private ImageRef avatar;

    /** 非表字段：搜索用出生年份（按 birthDate 的年份匹配） */
    @TableField(exist = false)
    private Integer birthYear;

    @Data
    public static class ImageRef {
        private String id;
        private String url;
    }
}
