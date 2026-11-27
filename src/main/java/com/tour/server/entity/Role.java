package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("d_role")
public class Role {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String value;
    private String label;
    private String description;
    private Integer sortOrder;
    private LocalDateTime createTime;
}
