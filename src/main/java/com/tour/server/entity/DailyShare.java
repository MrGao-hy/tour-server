package com.tour.server.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 日常分享（一次分享 = 一条记录，文件通过中间表 d_share_file 关联）
 */
@Data
@TableName("d_daily_share")
public class DailyShare {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    /** 封面文件ID（对应 d_upload_file.id） */
    private String fileId;

    private String userId;

    private String title;

    private String content;

    /** 封面文件访问地址 */
    private String shareUrl;

    /** 封面缩略图对象路径（thumb/ 目录，首次封面列表访问时懒生成后回写；为空表示尚未生成） */
    private String thumbPath;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;

    /** 非表字段：分享下的文件列表（按 sort_order） */
    @TableField(exist = false)
    private List<UploadFile> files;

    /** 非表字段：发布人昵称 */
    @TableField(exist = false)
    private String userName;

    /** 非表字段：发布人头像 */
    @TableField(exist = false)
    private User.ImageRef avatar;

    /** 非表字段：兼容前端旧字段，值同 id */
    @TableField(exist = false)
    private String groupId;

    /** 非表字段：兼容前端旧字段，值同 title */
    @TableField(exist = false)
    private String groupName;

    /** 非表字段：文件数量 */
    @TableField(exist = false)
    private Integer fileCount;
}




