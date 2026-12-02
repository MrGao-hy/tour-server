package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分享-文件关联（一对多）
 */
@Data
@TableName("d_share_file")
public class ShareFile {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    private String shareId;

    private String fileId;

    private Integer sortOrder;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}
