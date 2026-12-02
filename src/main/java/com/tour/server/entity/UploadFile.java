package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 上传文件（不直接存 share_id，与分享的关联在 d_share_file 中间表）
 */
@Data
@TableName("d_upload_file")
public class UploadFile {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    private String userId;
    private String primaryName;
    private String extension;
    private String fileType;
    private Long sizeBytes;
    private String sizeText;
    private String path;
    private String fileName;
    private String url;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;

    /** 非表字段：上传结果标识 */
    @TableField(exist = false)
    private Boolean success;

    /** 非表字段：上传提示 */
    @TableField(exist = false)
    private String message;
}
