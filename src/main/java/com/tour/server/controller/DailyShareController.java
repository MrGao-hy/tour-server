package com.tour.server.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tour.server.common.Result;
import com.tour.server.dto.request.PageRequest;
import com.tour.server.dto.response.PageResponse;
import com.tour.server.dto.response.ShareCoverResponse;
import com.tour.server.entity.DailyShare;
import com.tour.server.entity.UploadFile;
import com.tour.server.security.LoginUser;
import com.tour.server.service.DailyShareService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/daily/share")
@RequiredArgsConstructor
public class DailyShareController {

    private final DailyShareService shareService;

    /**
     * 发布日常（一次分享可带多个文件）
     * POST /api/daily/share/upload
     * multipart: file(可多个) + title(可选) + content(可选)
     */
    @PostMapping("/upload")
    public Result<DailyShare> upload(
            @RequestParam("file") List<MultipartFile> files,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "content", required = false) String content) {
        return Result.ok(shareService.publish(files, title, content, currentUserId()));
    }

    /** 从已上传文件创建分享（配合分片上传）：POST /api/daily/share/create */
    @PostMapping("/create")
    public Result<DailyShare> create(@RequestBody CreateShareRequest req) {
        return Result.ok(shareService.createFromFiles(req.getFileIds(), req.getTitle(), req.getContent(), currentUserId()));
    }

    /** 分页查询全部：POST /api/daily/share/all */
    @PostMapping("/all")
    public Result<PageResponse<DailyShare>> all(@RequestBody(required = false) PageRequest req) {
        return Result.ok(PageResponse.of(shareService.listShares(req == null ? new PageRequest() : req)));
    }

    /** 分页查询指定用户：POST /api/daily/share/user */
    @PostMapping("/user")
    public Result<PageResponse<DailyShare>> byUser(@RequestBody PageRequest req) {
        String userId = (req.getIn() != null && req.getIn().getUserId() != null)
                ? req.getIn().getUserId() : currentUserId();
        return Result.ok(PageResponse.of(shareService.listUserShares(userId, req)));
    }

    /** 分享封面列表（轻量分页，只返回首图缩略图 / 视频截图）：POST /api/daily/share/covers */
    @PostMapping("/covers")
    public Result<PageResponse<ShareCoverResponse>> covers(@RequestBody(required = false) PageRequest req) {
        return Result.ok(PageResponse.of(shareService.listShareCovers(req == null ? new PageRequest() : req)));
    }

    /** 分享详情（含文件列表）：POST /api/daily/share/detail?id=xxx */
    @PostMapping("/detail")
    public Result<DailyShare> detail(@RequestParam("id") String id) {
        return Result.ok(shareService.getShare(id));
    }

    /** 某分享下的文件列表：GET /api/daily/share/files?shareId=xxx */
    @GetMapping("/files")
    public Result<List<UploadFile>> files(@RequestParam("shareId") String shareId) {
        return Result.ok(shareService.listShareFiles(shareId));
    }

    /** 删除单个文件：POST /api/daily/share/delete?id=xxx */
    @PostMapping("/delete")
    public Result<Void> delete(@RequestParam("id") String id) {
        shareService.deleteFile(id, currentUserId(), isAdmin());
        return Result.ok();
    }

    /** 删除整个分享：POST /api/daily/share/delete/group?groupId=xxx */
    @PostMapping("/delete/group")
    public Result<Void> deleteGroup(@RequestParam("groupId") String groupId) {
        shareService.deleteGroup(groupId, currentUserId(), isAdmin());
        return Result.ok();
    }

    private String currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser lu) return lu.getUserId();
        return null;
    }

    private boolean isAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser lu) return lu.isAdmin();
        return false;
    }

    @lombok.Data
    public static class CreateShareRequest {
        /** 分片上传完成后拿到的文件 ID 列表，按顺序组装，第一个作封面 */
        private List<String> fileIds;
        private String title;
        private String content;
    }
}
