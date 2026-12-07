package com.tour.server.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tour.server.entity.User;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分享封面列表项（轻量）：每条只带首图缩略图 / 视频截图，
 * 点开详情再调 /daily/share/detail 拉全量文件
 */
@Data
public class ShareCoverResponse {

    /** 分享ID（详情、删除等接口使用） */
    private String shareId;

    private String title;

    /** 封面地址（完整 URL）：首图缩略图 / 视频截图；视频截图生成失败时为 null */
    private String coverUrl;

    /** 封面文件类型：image / video */
    private String coverType;

    /** 分享下的文件总数 */
    private Integer fileCount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    private String userId;

    /** 发布人昵称 */
    private String userName;

    /** 发布人头像 */
    private User.ImageRef avatar;
}
