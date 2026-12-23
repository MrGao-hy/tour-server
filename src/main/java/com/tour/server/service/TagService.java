package com.tour.server.service;

import com.tour.server.entity.Tag;

import java.util.Collection;
import java.util.List;

public interface TagService {

    /** 标签列表（按 sort_order、创建时间升序） */
    List<Tag> listTags();

    /** 新增标签（名称唯一），返回新标签 */
    Tag createTag(String name, Integer sortOrder, String color);

    /** 更新标签（字段传了才改；color 传空串清除颜色） */
    void updateTag(String id, String name, Integer sortOrder, String color);

    /** 删除标签（级联清理用户-标签关联） */
    void deleteTag(String id);

    /** 设置用户标签：全量替换（先删后插，tagIds 为空即清空） */
    void setUserTags(String userId, List<String> tagIds);

    /** 查询用户标签（按 sort_order 排序） */
    List<Tag> listUserTags(String userId);

    /** 按ID集合批量查标签（按 sort_order 排序，用于列表批量装配） */
    List<Tag> listTagsByIds(Collection<String> ids);
}
