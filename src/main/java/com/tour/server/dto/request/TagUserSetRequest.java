package com.tour.server.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class TagUserSetRequest {

    @NotBlank(message = "用户ID不能为空")
    private String userId;

    /** 标签ID字符串集合（空数组 / 不传 = 清空该用户全部标签） */
    private List<String> tagIds;
}
