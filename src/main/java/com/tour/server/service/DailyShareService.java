package com.tour.server.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tour.server.dto.request.PageRequest;
import com.tour.server.dto.response.ShareCoverResponse;
import com.tour.server.entity.DailyShare;
import com.tour.server.entity.UploadFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface DailyShareService {

    /**
     * 发布日常：一次分享多文件，写入 d_daily_share + d_upload_file + d_share_file（同一事务）
     */
    DailyShare publish(List<MultipartFile> files, String title, String content, String userId);

    /** 从已上传文件创建分享（配合分片上传：文件先行分片上传拿到 id，再组装分享） */
    DailyShare createFromFiles(List<String> fileIds, String title, String content, String userId);

    /** 分页查询分享列表（通过中间表装配文件，无 N+1） */
    IPage<DailyShare> listShares(PageRequest req);

    /** 分页查询指定用户的分享 */
    IPage<DailyShare> listUserShares(String targetUserId, PageRequest req);

    /** 分页查询分享封面列表（轻量：只返回首图缩略图 / 视频截图，不含文件明细） */
    IPage<ShareCoverResponse> listShareCovers(PageRequest req);

    /** 查询单条分享详情（含文件列表） */
    DailyShare getShare(String shareId);

    /** 查询某分享下的文件列表 */
    List<UploadFile> listShareFiles(String shareId);

    /** 删除单个文件（同步清理中间表与封面引用，仅本人或管理员） */
    void deleteFile(String fileId, String userId, boolean admin);

    /** 删除整个分享（同步清理中间表与文件，仅本人或管理员） */
    void deleteGroup(String shareId, String userId, boolean admin);

    /** 上传头像（非分享类上传） */
    UploadFile uploadAvatar(MultipartFile file, String userId);

    /** 删除上传文件（通用） */
    void deleteUpload(String id, String userId, boolean admin);
}
