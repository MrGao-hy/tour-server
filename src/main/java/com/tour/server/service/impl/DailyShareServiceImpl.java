package com.tour.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.dto.request.PageRequest;
import com.tour.server.dto.response.ShareCoverResponse;
import com.tour.server.entity.DailyShare;
import com.tour.server.entity.ShareFile;
import com.tour.server.entity.UploadFile;
import com.tour.server.entity.User;
import com.tour.server.mapper.DailyShareMapper;
import com.tour.server.mapper.ShareFileMapper;
import com.tour.server.mapper.UploadFileMapper;
import com.tour.server.mapper.UserMapper;
import com.tour.server.service.DailyShareService;
import com.tour.server.service.FileStorageService;
import com.tour.server.service.ThumbnailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DailyShareServiceImpl implements DailyShareService {

    private final DailyShareMapper shareMapper;
    private final UploadFileMapper fileMapper;
    private final ShareFileMapper shareFileMapper;
    private final UserMapper userMapper;
    private final FileStorageService storageService;
    private final ThumbnailService thumbnailService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DailyShare publish(List<MultipartFile> files, String title, String content, String userId) {
        if (files == null || files.isEmpty()) {
            throw new BizException(ResultCode.PARAM_ERROR, "至少上传一个文件");
        }

        LocalDateTime now = LocalDateTime.now();
        String date = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        List<String> storedPaths = new ArrayList<>();
        List<UploadFile> uploaded = new ArrayList<>();

        try {
            // 1. 文件先落盘并入库，拿到生成的文件 ID
            for (MultipartFile f : files) {
                if (f == null || f.isEmpty()) continue;
                UploadFile uf = storageService.store(f, userId, "daily_share", date);
                uf.setCreateTime(now);
                uf.setUpdateTime(now);
                uf.setSuccess(true);
                uf.setMessage("上传成功");
                fileMapper.insert(uf);
                storedPaths.add(uf.getPath());
                uploaded.add(uf);
            }
            if (uploaded.isEmpty()) {
                throw new BizException(ResultCode.PARAM_ERROR, "上传文件不能为空");
            }

            // 2. 创建分享，封面取第一个文件
            DailyShare share = new DailyShare();
            share.setUserId(userId);
            share.setTitle(title);
            share.setContent(content);
            share.setFileId(uploaded.get(0).getId());
            share.setShareUrl(uploaded.get(0).getUrl());
            share.setCreateTime(now);
            share.setUpdateTime(now);
            shareMapper.insert(share);

            // 3. 写中间表：一个分享对应多个文件
            int order = 1;
            for (UploadFile uf : uploaded) {
                ShareFile link = new ShareFile();
                link.setShareId(share.getId());
                link.setFileId(uf.getId());
                link.setSortOrder(order++);
                link.setCreateTime(now);
                shareFileMapper.insert(link);
            }

            share.setFiles(uploaded);
            share.setFileCount(uploaded.size());
            share.setGroupId(share.getId());
            share.setGroupName(title);
            // 库里存相对路径，响应统一返回完整 URL
            uploaded.forEach(uf -> uf.setUrl(storageService.publicUrl(uf.getPath())));
            share.setShareUrl(storageService.publicUrl(uploaded.get(0).getPath()));
            return share;
        } catch (RuntimeException e) {
            // 事务回滚数据库，但文件已写入磁盘，需补偿删除
            storedPaths.forEach(storageService::delete);
            throw e;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DailyShare createFromFiles(List<String> fileIds, String title, String content, String userId) {
        if (fileIds == null || fileIds.isEmpty()) {
            throw new BizException(ResultCode.PARAM_ERROR, "至少选择一个文件");
        }
        List<String> distinctIds = fileIds.stream().filter(StringUtils::hasText).distinct().toList();
        if (distinctIds.isEmpty()) {
            throw new BizException(ResultCode.PARAM_ERROR, "至少选择一个文件");
        }

        List<UploadFile> files = fileMapper.selectBatchIds(distinctIds);
        if (files.size() != distinctIds.size()) {
            throw new BizException(ResultCode.NOT_FOUND, "存在无效的文件ID");
        }
        // 仅允许用自己上传的文件组装分享
        files.forEach(f -> checkOwner(f.getUserId(), userId, false));

        LocalDateTime now = LocalDateTime.now();
        DailyShare share = new DailyShare();
        share.setUserId(userId);
        share.setTitle(title);
        share.setContent(content);
        share.setFileId(files.get(0).getId());
        share.setCreateTime(now);
        share.setUpdateTime(now);
        shareMapper.insert(share);

        int order = 1;
        for (UploadFile f : files) {
            ShareFile link = new ShareFile();
            link.setShareId(share.getId());
            link.setFileId(f.getId());
            link.setSortOrder(order++);
            link.setCreateTime(now);
            shareFileMapper.insert(link);
        }

        // 响应装配：库存相对路径，返回完整 URL
        share.setFiles(files);
        share.setFileCount(files.size());
        share.setGroupId(share.getId());
        share.setGroupName(title);
        files.forEach(f -> f.setUrl(storageService.publicUrl(f.getPath())));
        share.setShareUrl(storageService.publicUrl(files.get(0).getPath()));
        return share;
    }

    @Override
    public IPage<DailyShare> listShares(PageRequest req) {
        IPage<DailyShare> result = shareMapper.selectPage(pageOf(req), shareQuery(req));
        enrich(result.getRecords());
        return result;
    }

    @Override
    public IPage<ShareCoverResponse> listShareCovers(PageRequest req) {
        IPage<DailyShare> result = shareMapper.selectPage(pageOf(req), shareQuery(req));
        Page<ShareCoverResponse> covers = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        covers.setRecords(assembleCovers(result.getRecords()));
        return covers;
    }

    /** 列表通用查询条件：in.userId 精确、标题模糊，按创建时间倒序 */
    private LambdaQueryWrapper<DailyShare> shareQuery(PageRequest req) {
        LambdaQueryWrapper<DailyShare> q = new LambdaQueryWrapper<>();
        if (req.getIn() != null) {
            if (StringUtils.hasText(req.getIn().getUserId())) {
                q.eq(DailyShare::getUserId, req.getIn().getUserId());
            }
            String title = StringUtils.hasText(req.getIn().getTitle())
                    ? req.getIn().getTitle() : req.getIn().getShareTitle();
            if (StringUtils.hasText(title)) {
                q.like(DailyShare::getTitle, title);
            }
        }
        q.orderByDesc(DailyShare::getCreateTime);
        return q;
    }

    @Override
    public IPage<DailyShare> listUserShares(String targetUserId, PageRequest req) {
        Page<DailyShare> page = pageOf(req);
        IPage<DailyShare> result = shareMapper.selectPage(page,
                new LambdaQueryWrapper<DailyShare>()
                        .eq(DailyShare::getUserId, targetUserId)
                        .orderByDesc(DailyShare::getCreateTime));
        enrich(result.getRecords());
        return result;
    }

    @Override
    public DailyShare getShare(String shareId) {
        DailyShare share = shareMapper.selectById(shareId);
        if (share == null) throw new BizException(ResultCode.NOT_FOUND, "分享不存在");
        enrich(List.of(share));
        return share;
    }

    @Override
    public List<UploadFile> listShareFiles(String shareId) {
        List<ShareFile> links = shareFileMapper.selectList(
                new LambdaQueryWrapper<ShareFile>()
                        .eq(ShareFile::getShareId, shareId)
                        .orderByAsc(ShareFile::getSortOrder)
                        .orderByAsc(ShareFile::getCreateTime));
        if (links.isEmpty()) return List.of();
        List<String> fileIds = links.stream().map(ShareFile::getFileId).toList();
        Map<String, UploadFile> fileMap = fileMapper.selectBatchIds(fileIds).stream()
                .collect(Collectors.toMap(UploadFile::getId, Function.identity(), (a, b) -> a));
        List<UploadFile> result = new ArrayList<>();
        for (ShareFile link : links) {
            UploadFile f = fileMap.get(link.getFileId());
            if (f != null) result.add(f);
        }
        result.forEach(f -> f.setUrl(storageService.publicUrl(f.getPath())));
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFile(String fileId, String userId, boolean admin) {
        UploadFile file = fileMapper.selectById(fileId);
        if (file == null) throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        checkOwner(file.getUserId(), userId, admin);

        // 清理中间表；若删除的是封面，重新指定封面
        List<ShareFile> links = shareFileMapper.selectList(
                new LambdaQueryWrapper<ShareFile>().eq(ShareFile::getFileId, fileId));
        for (ShareFile link : links) {
            DailyShare share = shareMapper.selectById(link.getShareId());
            shareFileMapper.deleteById(link.getId());
            if (share != null && fileId.equals(share.getFileId())) {
                List<ShareFile> rest = shareFileMapper.selectList(
                        new LambdaQueryWrapper<ShareFile>()
                                .eq(ShareFile::getShareId, link.getShareId())
                                .orderByAsc(ShareFile::getSortOrder));
                if (rest.isEmpty()) {
                    share.setFileId(null);
                    share.setShareUrl(null);
                } else {
                    UploadFile cover = fileMapper.selectById(rest.get(0).getFileId());
                    share.setFileId(cover == null ? null : cover.getId());
                    share.setShareUrl(cover == null ? null : cover.getUrl());
                }
                share.setUpdateTime(LocalDateTime.now());
                shareMapper.updateById(share);
                // 封面已顺延，旧封面缩略图失效；updateById 默认忽略 null 字段，需显式置空
                shareMapper.update(null, new LambdaUpdateWrapper<DailyShare>()
                        .eq(DailyShare::getId, share.getId())
                        .set(DailyShare::getThumbPath, null));
            }
        }

        // 若该文件是头像，清空引用
        User user = userMapper.selectById(file.getUserId());
        if (user != null && fileId.equals(user.getAvatarFileId())) {
            user.setAvatarFileId(null);
            userMapper.updateById(user);
        }

        fileMapper.deleteById(fileId);
        // 源文件与派生缩略图对象一并提交后清理
        List<String> cleanup = new ArrayList<>();
        if (StringUtils.hasText(file.getPath())) {
            cleanup.add(file.getPath());
            cleanup.addAll(thumbnailService.derivedPaths(file.getPath()));
        }
        deleteFilesAfterCommit(cleanup);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteGroup(String shareId, String userId, boolean admin) {
        DailyShare share = shareMapper.selectById(shareId);
        if (share == null) throw new BizException(ResultCode.NOT_FOUND, "分享不存在");
        checkOwner(share.getUserId(), userId, admin);

        List<ShareFile> links = shareFileMapper.selectList(
                new LambdaQueryWrapper<ShareFile>().eq(ShareFile::getShareId, shareId));
        List<String> fileIds = links.stream().map(ShareFile::getFileId).distinct().toList();
        List<UploadFile> files = fileIds.isEmpty() ? List.of() : fileMapper.selectBatchIds(fileIds);

        shareFileMapper.delete(new LambdaQueryWrapper<ShareFile>().eq(ShareFile::getShareId, shareId));
        if (!fileIds.isEmpty()) fileMapper.deleteBatchIds(fileIds);
        shareMapper.deleteById(shareId);

        // 源文件与派生缩略图对象一并提交后清理
        List<String> paths = files.stream().map(UploadFile::getPath).filter(StringUtils::hasText).toList();
        List<String> cleanup = new ArrayList<>(paths);
        paths.forEach(p -> cleanup.addAll(thumbnailService.derivedPaths(p)));
        deleteFilesAfterCommit(cleanup);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UploadFile uploadAvatar(MultipartFile file, String userId) {
        User user = userMapper.selectById(userId);
        String oldAvatarFileId = user == null ? null : user.getAvatarFileId();

        UploadFile uf = storageService.store(file, userId, "avatar", null);
        LocalDateTime now = LocalDateTime.now();
        uf.setCreateTime(now);
        uf.setUpdateTime(now);
        uf.setSuccess(true);
        uf.setMessage("上传成功");
        fileMapper.insert(uf);

        if (user != null) {
            user.setAvatarFileId(uf.getId());
            user.setUpdateTime(now);
            userMapper.updateById(user);
        }

        // 新头像已生效，旧头像复用通用删除逻辑清理（文件记录 + MinIO 对象，事务提交后删除）
        // 旧记录可能因历史删除未清引用而缺失（悬空 avatar_file_id），缺失时跳过清理，不阻断本次上传
        if (StringUtils.hasText(oldAvatarFileId) && fileMapper.selectById(oldAvatarFileId) != null) {
            deleteFile(oldAvatarFileId, userId, true);
        }

        uf.setUrl(storageService.publicUrl(uf.getPath()));
        return uf;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteUpload(String id, String userId, boolean admin) {
        deleteFile(id, userId, admin);
    }

    /** 批量装配文件列表、发布人、头像，避免 N+1 查询 */
    private void enrich(List<DailyShare> shares) {
        if (shares == null || shares.isEmpty()) return;

        List<String> shareIds = shares.stream().map(DailyShare::getId).toList();
        List<ShareFile> links = shareFileMapper.selectList(
                new LambdaQueryWrapper<ShareFile>()
                        .in(ShareFile::getShareId, shareIds)
                        .orderByAsc(ShareFile::getSortOrder)
                        .orderByAsc(ShareFile::getCreateTime));
        Map<String, List<String>> fileIdsByShare = links.stream().collect(Collectors.groupingBy(
                ShareFile::getShareId,
                Collectors.mapping(ShareFile::getFileId, Collectors.toList())));

        Set<String> allFileIds = new HashSet<>();
        fileIdsByShare.values().forEach(allFileIds::addAll);
        shares.stream().map(DailyShare::getFileId).filter(StringUtils::hasText).forEach(allFileIds::add);

        Map<String, UploadFile> fileMap = allFileIds.isEmpty() ? Map.of()
                : fileMapper.selectBatchIds(allFileIds).stream()
                    .collect(Collectors.toMap(UploadFile::getId, Function.identity(), (a, b) -> a));

        List<String> userIds = shares.stream().map(DailyShare::getUserId).distinct().toList();
        Map<String, User> userMap = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                    .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        List<String> avatarIds = userMap.values().stream()
                .map(User::getAvatarFileId).filter(StringUtils::hasText).distinct().toList();
        Map<String, UploadFile> avatarMap = avatarIds.isEmpty() ? Map.of()
                : fileMapper.selectBatchIds(avatarIds).stream()
                    .collect(Collectors.toMap(UploadFile::getId, Function.identity(), (a, b) -> a));

        for (DailyShare share : shares) {
            List<String> ids = fileIdsByShare.getOrDefault(share.getId(), List.of());
            List<UploadFile> files = new ArrayList<>();
            for (String fid : ids) {
                UploadFile f = fileMap.get(fid);
                if (f != null) files.add(f);
            }
            share.setFiles(files);
            share.setFileCount(files.size());
            // 库存相对路径 -> 完整 URL（以 path 为准动态重算，换域名只需改配置）
            files.forEach(f -> f.setUrl(storageService.publicUrl(f.getPath())));
            if (StringUtils.hasText(share.getFileId()) && !files.isEmpty()) {
                UploadFile cover = files.stream()
                        .filter(f -> share.getFileId().equals(f.getId()))
                        .findFirst().orElse(files.get(0));
                share.setShareUrl(storageService.publicUrl(cover.getPath()));
            }
            // 兼容前端旧字段
            share.setGroupId(share.getId());
            share.setGroupName(share.getTitle());

            User u = share.getUserId() == null ? null : userMap.get(share.getUserId());
            if (u != null) {
                share.setUserName(u.getUserName());
                // 注意：Map.of() 不允许 null key，必须先判空
                UploadFile av = StringUtils.hasText(u.getAvatarFileId())
                        ? avatarMap.get(u.getAvatarFileId()) : null;
                if (av != null) {
                    User.ImageRef ref = new User.ImageRef();
                    ref.setId(av.getId());
                    ref.setUrl(storageService.publicUrl(av.getPath()));
                    share.setAvatar(ref);
                }
            }
        }
    }

    /** 批量装配封面列表项：封面取 fileId 指定文件（缺失则按 sort_order 第一个），缩略图/截图按需懒生成 */
    private List<ShareCoverResponse> assembleCovers(List<DailyShare> shares) {
        if (shares == null || shares.isEmpty()) return List.of();

        List<String> shareIds = shares.stream().map(DailyShare::getId).toList();
        List<ShareFile> links = shareFileMapper.selectList(
                new LambdaQueryWrapper<ShareFile>()
                        .in(ShareFile::getShareId, shareIds)
                        .orderByAsc(ShareFile::getSortOrder)
                        .orderByAsc(ShareFile::getCreateTime));
        Map<String, List<String>> fileIdsByShare = links.stream().collect(Collectors.groupingBy(
                ShareFile::getShareId,
                Collectors.mapping(ShareFile::getFileId, Collectors.toList())));

        Set<String> allFileIds = new HashSet<>();
        fileIdsByShare.values().forEach(allFileIds::addAll);
        shares.stream().map(DailyShare::getFileId).filter(StringUtils::hasText).forEach(allFileIds::add);
        Map<String, UploadFile> fileMap = allFileIds.isEmpty() ? Map.of()
                : fileMapper.selectBatchIds(allFileIds).stream()
                    .collect(Collectors.toMap(UploadFile::getId, Function.identity(), (a, b) -> a));

        List<String> userIds = shares.stream().map(DailyShare::getUserId)
                .filter(StringUtils::hasText).distinct().toList();
        Map<String, User> userMap = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                    .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        List<String> avatarIds = userMap.values().stream()
                .map(User::getAvatarFileId).filter(StringUtils::hasText).distinct().toList();
        Map<String, UploadFile> avatarMap = avatarIds.isEmpty() ? Map.of()
                : fileMapper.selectBatchIds(avatarIds).stream()
                    .collect(Collectors.toMap(UploadFile::getId, Function.identity(), (a, b) -> a));

        List<ShareCoverResponse> items = new ArrayList<>();
        for (DailyShare share : shares) {
            ShareCoverResponse item = new ShareCoverResponse();
            item.setShareId(share.getId());
            item.setTitle(share.getTitle());
            item.setCreateTime(share.getCreateTime());
            item.setUserId(share.getUserId());

            User u = share.getUserId() == null ? null : userMap.get(share.getUserId());
            if (u != null) {
                item.setUserName(u.getUserName());
                // 注意：Map.of() 不允许 null key，必须先判空
                UploadFile av = StringUtils.hasText(u.getAvatarFileId())
                        ? avatarMap.get(u.getAvatarFileId()) : null;
                if (av != null) {
                    User.ImageRef ref = new User.ImageRef();
                    ref.setId(av.getId());
                    ref.setUrl(storageService.publicUrl(av.getPath()));
                    item.setAvatar(ref);
                }
            }

            List<String> ids = fileIdsByShare.getOrDefault(share.getId(), List.of());
            item.setFileCount(countPresent(ids, fileMap));
            UploadFile cover = pickCover(share.getFileId(), ids, fileMap);
            if (cover != null) {
                item.setCoverType(cover.getFileType());
                item.setCoverUrl(resolveCoverUrl(share, cover));
            }
            items.add(item);
        }
        return items;
    }

    /**
     * 封面地址解析：thumb_path 已回写直接读库返回；否则懒生成并回写
     * （只更新缩略图列，避免整实体回写覆盖并发修改）。
     * 生成失败降级：图片回退原图 URL，视频回 null（前端按 coverType 显示占位图标）。
     */
    private String resolveCoverUrl(DailyShare share, UploadFile cover) {
        boolean video = "video".equals(cover.getFileType());
        String thumbPath = share.getThumbPath();
        if (!StringUtils.hasText(thumbPath)) {
            thumbPath = thumbnailService.ensureThumbnail(cover);
            if (StringUtils.hasText(thumbPath)) {
                share.setThumbPath(thumbPath);
                shareMapper.update(null, new LambdaUpdateWrapper<DailyShare>()
                        .eq(DailyShare::getId, share.getId())
                        .set(DailyShare::getThumbPath, thumbPath));
            }
        }
        return StringUtils.hasText(thumbPath)
                ? storageService.publicUrl(thumbPath)
                : (video ? null : storageService.publicUrl(cover.getPath()));
    }

    /** 封面文件：fileId 指定的文件优先，缺失（如封面已被删）则取排序第一个 */
    private UploadFile pickCover(String coverFileId, List<String> orderedIds, Map<String, UploadFile> fileMap) {
        if (StringUtils.hasText(coverFileId)) {
            UploadFile byId = fileMap.get(coverFileId);
            if (byId != null) return byId;
        }
        for (String fid : orderedIds) {
            UploadFile f = fileMap.get(fid);
            if (f != null) return f;
        }
        return null;
    }

    private int countPresent(List<String> ids, Map<String, UploadFile> fileMap) {
        int n = 0;
        for (String fid : ids) {
            if (fileMap.containsKey(fid)) n++;
        }
        return n;
    }

    /** 事务提交成功后再删磁盘文件，避免回滚导致文件丢失但记录还在 */
    private void deleteFilesAfterCommit(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    paths.forEach(storageService::delete);
                }
            });
        } else {
            paths.forEach(storageService::delete);
        }
    }

    private Page<DailyShare> pageOf(PageRequest req) {
        int current = req.getCurrent() == null || req.getCurrent() < 1 ? 1 : req.getCurrent();
        int size = req.getSize() == null || req.getSize() < 1 ? 10 : req.getSize();
        return new Page<>(current, size);
    }

    private void checkOwner(String ownerId, String userId, boolean admin) {
        if (!admin && !Objects.equals(ownerId, userId)) {
            throw new BizException(ResultCode.FORBIDDEN, "只能操作自己的内容");
        }
    }
}
