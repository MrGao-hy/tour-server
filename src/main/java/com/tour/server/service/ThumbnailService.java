package com.tour.server.service;

import com.tour.server.entity.UploadFile;

import java.util.List;

/**
 * 封面缩略图 / 视频截图服务：按需懒生成并缓存到 MinIO 独立 thumb/ 目录
 * （确定性派生对象名 thumb/{源path}，历史数据自动兼容）；
 * 生成成功后由调用方回写分享表 thumb_path，后续请求直接读库不再判断
 */
public interface ThumbnailService {

    /**
     * 确保封面缩略图已生成并缓存到 MinIO thumb/ 目录，返回缩略图对象 key（thumb/{源path}）。
     * 对象已存在直接复用；生成失败返回 null，由调用方降级（图片回退原图 / 视频回 null）。
     */
    String ensureThumbnail(UploadFile file);

    /** 文件对应的派生缩略图对象 key 列表（删除源文件时需同步清理，避免垃圾残留） */
    List<String> derivedPaths(String path);
}
