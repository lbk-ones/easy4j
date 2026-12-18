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
package io.github.lbkones.dbaccess.dialect;

import lombok.Data;

import java.sql.PreparedStatement;
import java.util.List;

@Data
public class PsResult {

    /**
     * 如果是批量的那么这个sql会有多个
     */
    private List<String> sql;

    /**
     * 耗时如果是批量执行的那么这个是所有加起来的耗时，并不能看出单个sql的耗时
     */
    private long costTime;

    /**
     * 暂时没返回回来，给未来预留的
     */
    private PreparedStatement preparedStatement;

    /**
     * 受影响的条数
     */
    private long effectRows;
}
