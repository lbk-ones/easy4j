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
package ej.spring.boot.starter.test.bootstartertest.service;

import com.baomidou.mybatisplus.extension.service.IService;
import io.github.lbkones.dbaccess.domain.SysLogRecord;

import java.util.Date;
import java.util.List;

/**
 * SysLogRecord 服务接口
 */
public interface SysLogRecordService extends IService<SysLogRecord> {

    /**
     * 根据标签查询日志记录
     */
    List<SysLogRecord> getByTag(String tag);

    /**
     * 根据操作人代码查询日志记录
     */
    List<SysLogRecord> getByOperateCode(String operateCode);

    /**
     * 根据创建日期范围查询日志记录
     */
    List<SysLogRecord> getByCreateDateBetween(Date startDate, Date endDate);

    /**
     * 批量删除日志记录
     */
    boolean batchDelete(List<String> ids);

}