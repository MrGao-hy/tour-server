package com.tour.server.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class TagSaveRequest {

    @NotBlank(message = "标签名称不能为空")
    @Size(max = 50, message = "标签名称最长 50 字")
    private String name;

    /** 颜色（可选，#RRGGBB，空串视为未设置） */
    @Pattern(regexp = "^$|^#[0-9A-Fa-f]{6}$", message = "颜色格式应为 #RRGGBB")
    private String color;

    /** 排序（可选，默认 0，越小越靠前） */
    private Integer sortOrder;
}
