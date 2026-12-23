package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/** 用户-标签多对多关联（结构对齐 d_user_role） */
@Data
@TableName("d_user_tag")
public class UserTag {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    private String userId;
    private String tagId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
