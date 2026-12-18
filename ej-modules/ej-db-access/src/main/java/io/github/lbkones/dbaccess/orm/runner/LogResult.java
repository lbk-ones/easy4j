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
package io.github.lbkones.dbaccess.orm.runner;

import lombok.Data;

import java.util.Date;

@Data
public class LogResult {


    private String sql;

    /**
     * 耗时如果是批量执行的那么这个是所有加起来的耗时，并不能看出单个sql的耗时
     */
    private long costTime;


    // sql解析前的时间
    private long beginTime;
    private long getConnectionTime;
    private long paramHandlerTime;


    // 真正执行的开始时间
    private Date exeBeginTime;


    // sql真正执行的耗时
    private long exeTime;

    /**
     * 受影响的条数,或者说count的结果
     */
    private int effectRows;

}
