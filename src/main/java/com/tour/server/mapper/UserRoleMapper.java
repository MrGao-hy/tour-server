package com.tour.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tour.server.entity.UserRole;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface UserRoleMapper extends BaseMapper<UserRole> {

    /** 查询用户的角色ID列表 */
    List<Long> selectRoleIdsByUserId(String userId);
}
