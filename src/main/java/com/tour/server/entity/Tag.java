package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

@Data
@TableName("d_tag")
public class Tag {

    /** 主键：19 位雪花 ID 字符串（避免前端 JS Number 精度丢失，对齐 User/DailyShare 惯例） */
    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    /** 标签名称（唯一） */
    private String name;

    /** 颜色（可空，#RRGGBB，用于前端展示） */
    private String color;

    /** 排序（越小越靠前） */
    private Integer sortOrder;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}
