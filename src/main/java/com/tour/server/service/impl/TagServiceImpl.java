package com.tour.server.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tour.server.common.BizException;
import com.tour.server.common.ResultCode;
import com.tour.server.entity.Tag;
import com.tour.server.entity.UserTag;
import com.tour.server.mapper.TagMapper;
import com.tour.server.mapper.UserMapper;
import com.tour.server.mapper.UserTagMapper;
import com.tour.server.service.TagService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TagServiceImpl implements TagService {

    private final TagMapper tagMapper;
    private final UserTagMapper userTagMapper;
    private final UserMapper userMapper;

    @Override
    public List<Tag> listTagsByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return tagMapper.selectList(new LambdaQueryWrapper<Tag>()
                .in(Tag::getId, ids)
                .orderByAsc(Tag::getSortOrder)
                .orderByAsc(Tag::getCreateTime));
    }

    @Override
    public List<Tag> listTags() {
        return tagMapper.selectList(new LambdaQueryWrapper<Tag>()
                .orderByAsc(Tag::getSortOrder)
                .orderByAsc(Tag::getCreateTime));
    }

    @Override
    public Tag createTag(String name, Integer sortOrder, String color) {
        String trimmed = name.trim();
        if (tagMapper.selectCount(new LambdaQueryWrapper<Tag>().eq(Tag::getName, trimmed)) > 0) {
            throw new BizException(ResultCode.DUPLICATE, "标签已存在");
        }
        Tag tag = new Tag();
        tag.setName(trimmed);
        tag.setSortOrder(sortOrder == null ? 0 : sortOrder);
        tag.setColor(StringUtils.hasText(color) ? color.trim() : null);
        tag.setCreateTime(LocalDateTime.now());
        tag.setUpdateTime(tag.getCreateTime());
        tagMapper.insert(tag);
        return tag;
    }

    @Override
    public void updateTag(String id, String name, Integer sortOrder, String color) {
        Tag tag = tagMapper.selectById(id);
        if (tag == null) throw new BizException(ResultCode.NOT_FOUND, "标签不存在");
        if (StringUtils.hasText(name)) {
            String trimmed = name.trim();
            if (tagMapper.selectCount(new LambdaQueryWrapper<Tag>()
                    .eq(Tag::getName, trimmed).ne(Tag::getId, id)) > 0) {
                throw new BizException(ResultCode.DUPLICATE, "标签已存在");
            }
            tag.setName(trimmed);
        }
        if (sortOrder != null) tag.setSortOrder(sortOrder);
        // 颜色：传空串清除，传非空更新，不传不动
        if (color != null) tag.setColor(color.isBlank() ? null : color.trim());
        tag.setUpdateTime(LocalDateTime.now());
        tagMapper.updateById(tag);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteTag(String id) {
        if (tagMapper.selectById(id) == null) throw new BizException(ResultCode.NOT_FOUND, "标签不存在");
        // 级联清理中间表，避免悬空关联
        userTagMapper.delete(new LambdaQueryWrapper<UserTag>().eq(UserTag::getTagId, id));
        tagMapper.deleteById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setUserTags(String userId, List<String> tagIds) {
        if (userMapper.selectById(userId) == null) throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        List<String> distinctIds = tagIds == null ? List.of()
                : tagIds.stream().filter(StringUtils::hasText).distinct().toList();
        // 校验标签都存在，防悬空引用
        if (!distinctIds.isEmpty()
                && tagMapper.selectBatchIds(distinctIds).size() != distinctIds.size()) {
            throw new BizException(ResultCode.NOT_FOUND, "存在无效的标签ID");
        }
        // 全量替换：先删后插（与 setUserRoles 一致）
        userTagMapper.delete(new LambdaQueryWrapper<UserTag>().eq(UserTag::getUserId, userId));
        for (String tagId : distinctIds) {
            UserTag ut = new UserTag();
            ut.setUserId(userId);
            ut.setTagId(tagId);
            ut.setCreateTime(LocalDateTime.now());
            userTagMapper.insert(ut);
        }
    }

    @Override
    public List<Tag> listUserTags(String userId) {
        List<String> tagIds = userTagMapper.selectList(new LambdaQueryWrapper<UserTag>()
                        .eq(UserTag::getUserId, userId))
                .stream().map(UserTag::getTagId).toList();
        if (tagIds.isEmpty()) return List.of();
        return tagMapper.selectList(new LambdaQueryWrapper<Tag>()
                .in(Tag::getId, tagIds)
                .orderByAsc(Tag::getSortOrder)
                .orderByAsc(Tag::getCreateTime));
    }
}
