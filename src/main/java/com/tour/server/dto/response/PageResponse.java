package com.tour.server.dto.response;

import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.Data;
import java.util.ArrayList;
import java.util.List;

/**
 * 对齐前端 Page<T> 结构（MyBatis-Plus IPage 序列化格式）
 */
@Data
public class PageResponse<T> {
    private List<T> records = new ArrayList<>();
    private long total;
    private long size;
    private long current;
    private long pages;

    public static <T> PageResponse<T> of(IPage<T> page) {
        PageResponse<T> r = new PageResponse<>();
        r.setRecords(page.getRecords());
        r.setTotal(page.getTotal());
        r.setSize(page.getSize());
        r.setCurrent(page.getCurrent());
        r.setPages(page.getPages());
        return r;
    }

    public static <T> PageResponse<T> of(List<T> list, long total, long size, long current) {
        PageResponse<T> r = new PageResponse<>();
        r.setRecords(list);
        r.setTotal(total);
        r.setSize(size);
        r.setCurrent(current);
        r.setPages(size == 0 ? 0 : (total + size - 1) / size);
        return r;
    }
}
