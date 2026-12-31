package com.tour.server.dto.request;

import lombok.Data;

import java.util.List;

@Data
public class PageRequest {
    /** 分页大小上限：防 size 传大值触发全表拉取 + enrich 放大查询 */
    public static final int MAX_PAGE_SIZE = 100;

    private Integer current = 1;
    private Integer size = 10;
    /** 前端搜索用的 in 条件（如 { userId: "xxx" }） */
    private InCondition in;
    /** 排序项（可选，按传入顺序生效；key 需在接口白名单内，白名单外忽略） */
    private List<Order> orders;

    /** 当前页（非法值兑底 1） */
    public int safeCurrent() {
        return current == null || current < 1 ? 1 : current;
    }

    /** 每页条数（非法值兑底 10，clamp 到上限） */
    public int safeSize() {
        return size == null || size < 1 ? 10 : Math.min(size, MAX_PAGE_SIZE);
    }

    @Data
    public static class InCondition {
        private String userId;
        private String userName;
        /** 新结构：分享标题 */
        private String title;
        /** 兼容前端旧字段 */
        private String shareTitle;
    }

    @Data
    public static class Order {
        /** 排序字段标识（各接口白名单内，如用户列表：age / createTime） */
        private String key;
        /** 方向：asc / desc，默认 asc */
        private String order;
    }
}
