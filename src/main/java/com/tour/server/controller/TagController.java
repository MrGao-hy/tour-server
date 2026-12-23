package com.tour.server.controller;

import com.tour.server.common.Result;
import com.tour.server.dto.request.TagDeleteRequest;
import com.tour.server.dto.request.TagSaveRequest;
import com.tour.server.dto.request.TagUpdateRequest;
import com.tour.server.dto.request.TagUserSetRequest;
import com.tour.server.entity.Tag;
import com.tour.server.security.LoginUser;
import com.tour.server.service.TagService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 标签模块：标签增删改查 + 给用户设置标签（多对多 d_user_tag）。
 * 查询类接口所有登录用户可用；增删改与打标仅管理员/经理。
 */
@RestController
@RequiredArgsConstructor
public class TagController {

    private final TagService tagService;

    /** 新增标签：POST /api/tag/add */
    @PostMapping("/tag/add")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Tag> add(@Valid @RequestBody TagSaveRequest req) {
        return Result.ok(tagService.createTag(req.getName(), req.getSortOrder(), req.getColor()));
    }

    /** 更新标签：POST /api/tag/update（字段传了才改） */
    @PostMapping("/tag/update")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Void> update(@Valid @RequestBody TagUpdateRequest req) {
        tagService.updateTag(req.getId(), req.getName(), req.getSortOrder(), req.getColor());
        return Result.ok();
    }

    /** 删除标签：POST /api/tag/delete（级联清理用户关联） */
    @PostMapping("/tag/delete")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Void> delete(@Valid @RequestBody TagDeleteRequest req) {
        tagService.deleteTag(req.getId());
        return Result.ok();
    }

    /** 标签列表：GET /api/tag/list（按 sort_order 升序） */
    @GetMapping("/tag/list")
    public Result<List<Tag>> list() {
        return Result.ok(tagService.listTags());
    }

    /** 设置用户标签：POST /api/tag/user/set（全量替换，tagIds 空即清空） */
    @PostMapping("/tag/user/set")
    @PreAuthorize("hasAnyAuthority('admin','manager')")
    public Result<Void> setUserTags(@Valid @RequestBody TagUserSetRequest req) {
        tagService.setUserTags(req.getUserId(), req.getTagIds());
        return Result.ok();
    }

    /** 查询用户标签：GET /api/tag/user?userId=（不传默认当前登录用户） */
    @GetMapping("/tag/user")
    public Result<List<Tag>> userTags(@RequestParam(required = false) String userId) {
        String target = (userId == null || userId.isBlank()) ? currentUserId() : userId;
        return Result.ok(tagService.listUserTags(target));
    }

    private String currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser lu) return lu.getUserId();
        return null; // SecurityConfig 已拦截未登录请求
    }
}
