package com.tour.server.dto.request;

import lombok.Data;

@Data
public class PageRequest {
    private Integer current = 1;
    private Integer size = 10;
    /** 前端搜索用的 in 条件（如 { userId: "xxx" }） */
    private InCondition in;

    @Data
    public static class InCondition {
        private String userId;
        private String userName;
        /** 新结构：分享标题 */
        private String title;
        /** 兼容前端旧字段 */
        private String shareTitle;
    }
}
