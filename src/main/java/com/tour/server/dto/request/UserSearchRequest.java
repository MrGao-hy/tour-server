package com.tour.server.dto.request;

import com.tour.server.entity.User;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 条件搜索用户请求：搜索字段复用 User 实体，附加分页参数
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class UserSearchRequest extends User {

    /** 当前页 */
    private Integer current = 1;

    /** 每页条数 */
    private Integer size = 10;
}
