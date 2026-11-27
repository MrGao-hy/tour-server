package com.tour.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tour.server.entity.UploadFile;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UploadFileMapper extends BaseMapper<UploadFile> {
}
