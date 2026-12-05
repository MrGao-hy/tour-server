package com.tour.server.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 姓氏拼音首字母分组逻辑测试（纯工具类，不启动 Spring） */
class SurnamePinyinUtilTest {

    @Test
    void specialSurnamesUseSurnameReading() {
        assertEquals("Z", SurnamePinyinUtil.firstLetter("曾志伟")); // 非 ceng
        assertEquals("S", SurnamePinyinUtil.firstLetter("单田芳")); // 非 dan
        assertEquals("X", SurnamePinyinUtil.firstLetter("解晓东")); // 非 jie
        assertEquals("Q", SurnamePinyinUtil.firstLetter("仇小明")); // 非 chou
        assertEquals("P", SurnamePinyinUtil.firstLetter("朴大华")); // 非 pu
        assertEquals("Z", SurnamePinyinUtil.firstLetter("查文斌")); // 非 cha
        assertEquals("G", SurnamePinyinUtil.firstLetter("盖丽丽")); // 非 gai
        assertEquals("O", SurnamePinyinUtil.firstLetter("区大明")); // 非 qu
        assertEquals("Y", SurnamePinyinUtil.firstLetter("乐嘉"));   // 非 le
    }

    @Test
    void compoundSurnames() {
        assertEquals("Y", SurnamePinyinUtil.firstLetter("尉迟恭"));   // yuchi
        assertEquals("M", SurnamePinyinUtil.firstLetter("万俟明"));   // moqi
        assertEquals("Z", SurnamePinyinUtil.firstLetter("长孙无忌")); // zhangsun
        assertEquals("O", SurnamePinyinUtil.firstLetter("欧阳修"));
    }

    @Test
    void commonSurnames() {
        assertEquals("Z", SurnamePinyinUtil.firstLetter("张三"));
        assertEquals("L", SurnamePinyinUtil.firstLetter("李四"));
        assertEquals("W", SurnamePinyinUtil.firstLetter("王五"));
        assertEquals("C", SurnamePinyinUtil.firstLetter("陈六"));
    }

    @Test
    void nonChineseNames() {
        assertEquals("T", SurnamePinyinUtil.firstLetter("Tom"));
        assertEquals("#", SurnamePinyinUtil.firstLetter("1号"));
        assertEquals("#", SurnamePinyinUtil.firstLetter(""));
        assertEquals("#", SurnamePinyinUtil.firstLetter("   "));
        assertEquals("#", SurnamePinyinUtil.firstLetter(null));
    }

    @Test
    void sortKeyUsesSurnameReading() {
        assertTrue(SurnamePinyinUtil.sortKey("曾志伟").startsWith("zeng"));
        assertTrue(SurnamePinyinUtil.sortKey("单田芳").startsWith("shan"));
        assertTrue(SurnamePinyinUtil.sortKey("欧阳娜娜").startsWith("ouyang"));
        assertTrue(SurnamePinyinUtil.sortKey("张三丰").startsWith("zhang"));
    }
}
