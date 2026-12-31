package com.tour.server.utils;

import com.tour.server.entity.User;

/**
 * 敏感信息脱敏工具：非管理员查看他人资料时，对身份证号、手机号就地打码。
 */
public final class SensitiveMaskUtil {

    private SensitiveMaskUtil() {}

    /** 用户对象敏感字段就地脱敏（身份证号、手机号、备用手机号） */
    public static void maskUser(User user) {
        if (user == null) return;
        user.setIdCard(maskIdCard(user.getIdCard()));
        user.setPhone(maskPhone(user.getPhone()));
        user.setPhoneBackup(maskPhone(user.getPhoneBackup()));
    }

    /** 手机号脱敏：保留前 3 后 4，如 138****5678；长度不足以安全遮盖时全部打码 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isEmpty()) return phone;
        int len = phone.length();
        if (len <= 7) return "*".repeat(len);
        return phone.substring(0, 3) + "****" + phone.substring(len - 4);
    }

    /** 身份证号脱敏：保留前 6 后 4（地址码与校验位，出生日期被遮），如 320102********1234；长度不足时全部打码 */
    public static String maskIdCard(String idCard) {
        if (idCard == null || idCard.isEmpty()) return idCard;
        int len = idCard.length();
        if (len <= 10) return "*".repeat(len);
        return idCard.substring(0, 6) + "********" + idCard.substring(len - 4);
    }
}
