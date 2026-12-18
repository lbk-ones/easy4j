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
package io.github.lbkones.scseata;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;

import java.util.List;

public class SqlFileSpiCollect implements SqlFileSpi {

    @Override
    public List<SqlFileEnums> collect() {
        Boolean property = Easy4j.getProperty(SysConstant.EASY4J_SEATA_ENABLE, Boolean.class);
        if(property!=null && property){
            return ListTs.asList(SqlFileEnums.DB_FENCE);
        }
        return List.of();
    }
}
