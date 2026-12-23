package com.tour.server.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TagDeleteRequest {

    @NotNull(message = "标签ID不能为空")
    private String id;
}
