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
package ej.spring.boot.starter.test.bootstartertest.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import ej.spring.boot.starter.test.bootstartertest.mapper.SysLogRecordMapper;
import ej.spring.boot.starter.test.bootstartertest.service.SysLogRecordService;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.List;

/**
 * SysLogRecord 服务实现类
 */
@Service
public class SysLogRecordServiceImpl extends ServiceImpl<SysLogRecordMapper, SysLogRecord> implements SysLogRecordService {

    @Override
    public List<SysLogRecord> getByTag(String tag) {
        return baseMapper.selectByTag(tag);
    }

    @Override
    public List<SysLogRecord> getByOperateCode(String operateCode) {
        return baseMapper.selectByOperateCode(operateCode);
    }

    @Override
    public List<SysLogRecord> getByCreateDateBetween(Date startDate, Date endDate) {
        return baseMapper.selectByCreateDateBetween(startDate, endDate);
    }

    @Override
    public boolean batchDelete(List<String> ids) {
        return removeByIds(ids);
    }
}    