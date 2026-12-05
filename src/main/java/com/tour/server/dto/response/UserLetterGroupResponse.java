package com.tour.server.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/** 用户列表按姓氏首字母分组（通讯录样式） */
@Data
@AllArgsConstructor
public class UserLetterGroupResponse {

    /** 首字母 A-Z；无法识别（空名、数字、emoji 等）归入 "#" */
    private String letter;

    private List<UserCardResponse> users;
}
