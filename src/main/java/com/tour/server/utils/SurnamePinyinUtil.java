package com.tour.server.utils;

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

import java.util.HashMap;
import java.util.Map;

/**
 * 姓氏拼音工具：用于用户列表按姓氏首字母分组（通讯录样式）。
 * 中文姓氏多音字多，通用拼音库按"最常用读音"返回会分组出错
 * （如"曾"通用读 céng，作姓读 zēng），因此先查特殊姓氏映射表，
 * 未覆盖的姓氏再用 TinyPinyin 取通用读音兜底。
 */
public final class SurnamePinyinUtil {

    private SurnamePinyinUtil() {}

    /** 拼音输出格式：无声调、小写 */
    private static final HanyuPinyinOutputFormat FORMAT = new HanyuPinyinOutputFormat();
    static {
        FORMAT.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
    }

    /** 特殊姓氏映射表（key 为姓氏汉字，value 为小写拼音全拼）；复姓 2 字优先匹配 */
    private static final Map<String, String> SPECIAL_SURNAMES = new HashMap<>();
    static {
        // ---- 复姓（2 字整体读音） ----
        SPECIAL_SURNAMES.put("万俟", "moqi");     // mò qí
        SPECIAL_SURNAMES.put("单于", "chanyu");   // chán yú
        SPECIAL_SURNAMES.put("尉迟", "yuchi");    // yù chí
        SPECIAL_SURNAMES.put("长孙", "zhangsun"); // zhǎng sūn
        // ---- 单姓（姓氏读音 ≠ 常用读音，会导致首字母分组错误） ----
        SPECIAL_SURNAMES.put("曾", "zeng");  // 通用 céng，姓读 zēng
        SPECIAL_SURNAMES.put("单", "shan");  // 通用 dān，姓读 shàn
        SPECIAL_SURNAMES.put("解", "xie");   // 通用 jiě，姓读 xiè
        SPECIAL_SURNAMES.put("仇", "qiu");   // 通用 chóu，姓读 qiú
        SPECIAL_SURNAMES.put("朴", "piao");  // 通用 pǔ，姓读 piáo
        SPECIAL_SURNAMES.put("查", "zha");   // 通用 chá，姓读 zhā
        SPECIAL_SURNAMES.put("盖", "ge");    // 通用 gài，姓读 gě
        SPECIAL_SURNAMES.put("区", "ou");    // 通用 qū，姓读 ōu
        SPECIAL_SURNAMES.put("乐", "yue");   // 通用 lè，姓读 yuè
        SPECIAL_SURNAMES.put("折", "she");   // 通用 zhé，姓读 shé
        SPECIAL_SURNAMES.put("种", "chong"); // 通用 zhǒng，姓读 chóng
        SPECIAL_SURNAMES.put("召", "shao");  // 通用 zhào，姓读 shào
        SPECIAL_SURNAMES.put("都", "du");    // 通用 dōu，姓读 dū
        SPECIAL_SURNAMES.put("蔚", "yu");    // 通用 wèi，姓读 yù
        SPECIAL_SURNAMES.put("秘", "bi");    // 通用 mì，姓读 bì
        SPECIAL_SURNAMES.put("覃", "qin");   // 通用 tán，姓读 qín
        SPECIAL_SURNAMES.put("缪", "miao");  // 通用 miù，姓读 miào
        SPECIAL_SURNAMES.put("宓", "fu");    // 通用 mì，姓读 fú
        SPECIAL_SURNAMES.put("郄", "qie");   // 通用 xì，姓读 qiè
        SPECIAL_SURNAMES.put("句", "gou");   // 通用 jù，姓读 gōu
        SPECIAL_SURNAMES.put("隗", "kui");   // 通用 wěi，姓读 kuí
    }

    /**
     * 取姓名的姓氏拼音（小写全拼）。
     * 优先命中特殊姓氏映射表（先复姓后单姓），否则用通用拼音兜底；空名返回 null。
     */
    public static String surnamePinyin(String name) {
        if (name == null || name.isBlank()) return null;
        String n = name.trim();
        String pinyin = null;
        if (n.length() >= 2) {
            pinyin = SPECIAL_SURNAMES.get(n.substring(0, 2)); // 复姓
        }
        if (pinyin == null) {
            pinyin = SPECIAL_SURNAMES.get(String.valueOf(n.charAt(0))); // 单字特殊姓
        }
        if (pinyin == null) {
            pinyin = commonPinyin(n.charAt(0)); // 通用读音兜底
        }
        return pinyin;
    }

    /** 单字通用拼音（无声调小写）；多音字取第一个；非汉字原样返回 */
    private static String commonPinyin(char c) {
        try {
            String[] arr = PinyinHelper.toHanyuPinyinStringArray(c, FORMAT);
            if (arr == null || arr.length == 0) return String.valueOf(c).toLowerCase();
            return arr[0];
        } catch (BadHanyuPinyinOutputFormatCombination e) {
            return String.valueOf(c).toLowerCase(); // 输出格式固定，不会触发
        }
    }

    /**
     * 取姓名的姓氏首字母（A-Z）；空名或非字母开头返回 "#"。
     */
    public static String firstLetter(String name) {
        String pinyin = surnamePinyin(name);
        if (pinyin == null || pinyin.isEmpty()) return "#";
        char c = Character.toUpperCase(pinyin.charAt(0));
        return (c >= 'A' && c <= 'Z') ? String.valueOf(c) : "#";
    }

    /**
     * 组内排序 key：姓氏用修正后的读音，名字部分逐字转通用拼音拼接。
     * 空名返回 "~"（保证排在最后）。
     */
    public static String sortKey(String name) {
        if (name == null || name.isBlank()) return "~";
        String n = name.trim();
        StringBuilder sb = new StringBuilder();
        int from = 1;
        if (n.length() >= 2 && SPECIAL_SURNAMES.containsKey(n.substring(0, 2))) {
            sb.append(SPECIAL_SURNAMES.get(n.substring(0, 2)));
            from = 2;
        } else {
            String surname = surnamePinyin(n);
            if (surname != null) sb.append(surname);
        }
        for (int i = from; i < n.length(); i++) {
            sb.append(commonPinyin(n.charAt(i)));
        }
        return sb.toString();
    }
}
