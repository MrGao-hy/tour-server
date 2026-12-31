package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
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
    /** 密文密码；序列化时永不外泄 */
    @JsonIgnore
    private String password;
    /** 密码盐值；仅服务端加密校验用，序列化时永不外泄 */
    @JsonIgnore
    private String salt;
    private String phone;
    private String phoneBackup;
    private String email;
    private String signature;
    /** 生日；详情接口按需求只返回年龄，置 null 后序列化时该字段不输出 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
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

    /** 非表字段：标签列表 */
    @TableField(exist = false)
    private List<Tag> tags;

    /** 非表字段：头像地址 */
    @TableField(exist = false)
    private ImageRef avatar;

    /** 非表字段：年龄（按 birthDate 换算的周岁，生日为空为 null） */
    @TableField(exist = false)
    private Integer age;

    /** 非表字段：搜索用出生年份（按 birthDate 的年份匹配） */
    @TableField(exist = false)
    private Integer birthYear;

    /** 非表字段：搜索用标签筛选（拥有该标签的用户才参与匹配） */
    @TableField(exist = false)
    private String tagId;

    @Data
    public static class ImageRef {
        private String id;
        private String url;
    }
}
