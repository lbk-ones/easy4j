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
package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.List;

/**
 * 为 MySQL 建表追加存储引擎、字符集、排序规则和内联表注释。
 *
 * @author bokun.li
 */
public class MysqlOpTableConstraints extends AbstractOpTableConstraints {

    public static final String DEFAULT_ENGINE = "InnoDB";
    public static final String DEFAULT_CHARSET = "utf8mb4";
    public static final String DEFAULT_CHARSET_COLLATE = "utf8mb4_general_ci";

    /**
     * 判断当前数据库是否适用 MySQL 表级属性。
     *
     * @param opContext 用于读取数据库类型的操作上下文
     * @return 基础方言为 MySQL 时返回 {@code true}
     */
    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getBaseDbType();
        return DbType.MYSQL.getDb().equals(dbType);
    }

    /**
     * 读取模型中指定的 MySQL 表属性，缺省时使用默认配置。注释作为转义后的字符串字面量写入。
     *
     * @return 可拼接到建表语句末尾的 MySQL 表级属性
     */
    @Override
    public List<String> getTableOptions() {
        OpContext opContext = getOpContext();
        CheckUtils.checkByLambda(opContext, OpContext::getDdlTableInfo);
        List<String> objects = ListTs.newList();
        DDLTableInfo ddlTableInfo = opContext.getDdlTableInfo();
        String comment = ddlTableInfo.getComment();
        objects.add("engine = " + StrUtil.blankToDefault(ddlTableInfo.getEngine(), DEFAULT_ENGINE));
        objects.add("default charset = " + StrUtil.blankToDefault(ddlTableInfo.getCharset(), DEFAULT_CHARSET));
        objects.add("collate = " + StrUtil.blankToDefault(ddlTableInfo.getCollate(), DEFAULT_CHARSET_COLLATE));
        if(StrUtil.isNotBlank(comment)){
            objects.add("comment " + opContext.getOpConfig().wrapSingleQuote(comment));
        }
        return objects;
    }
}
