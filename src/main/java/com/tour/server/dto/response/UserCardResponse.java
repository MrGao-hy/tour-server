package com.tour.server.dto.response;

import com.tour.server.entity.User;
import lombok.Data;

import java.util.List;

/** 用户卡片（按姓氏首字母分组接口使用，只含基础展示字段） */
@Data
public class UserCardResponse {

    private String id;

    /** 展示名称：优先真实姓名，为空取用户名 */
    private String name;

    /** 权限（角色 value 列表：admin/manager/vip/normal） */
    private List<String> roles;

    /** 个性签名 */
    private String signature;

    /** 标签列表（标签模块，按 sortOrder 升序；无标签为空数组） */
    private List<com.tour.server.entity.Tag> tags;

    /** 头像（后端动态拼接的完整 URL） */
    private User.ImageRef avatar;
}
