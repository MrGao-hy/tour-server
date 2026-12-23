package com.tour.server.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TagUpdateRequest {

    @NotNull(message = "标签ID不能为空")
    private String id;

    /** 标签名称（可选，传了才更新） */
    @Size(max = 50, message = "标签名称最长 50 字")
    private String name;

    /** 颜色（可选，#RRGGBB，传空串清除颜色） */
    @Pattern(regexp = "^$|^#[0-9A-Fa-f]{6}$", message = "颜色格式应为 #RRGGBB")
    private String color;

    /** 排序（可选，传了才更新） */
    private Integer sortOrder;
}
