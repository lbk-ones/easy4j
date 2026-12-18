/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ej.spring.boot.starter.test.bootstartertest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import org.apache.ibatis.annotations.Mapper;

import java.util.Date;
import java.util.List;

/**
 * SysLogRecord MyBatis-Plus Mapper接口
 */
@Mapper
public interface SysLogRecordMapper extends BaseMapper<SysLogRecord> {

    /**
     * 根据标签查询日志记录
     */
    List<SysLogRecord> selectByTag(String tag);

    /**
     * 根据操作人代码查询日志记录
     */
    List<SysLogRecord> selectByOperateCode(String operateCode);

    /**
     * 根据创建日期范围查询日志记录
     */
    List<SysLogRecord> selectByCreateDateBetween(Date startDate, Date endDate);
}    