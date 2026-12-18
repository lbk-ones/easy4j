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
package io.github.lbkones.dbaccess.orm.sql;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

import java.util.StringJoiner;

/**
 * 构造多行插入语句。实例由 SQL 工厂复用，仅使用本次调用的上下文和局部构造器。
 */
public class InsertSql extends AbsISql {

    /**
     * 判断当前操作是否为多行插入。
     *
     * @param context 当前操作上下文
     * @param <T> 实体类型
     * @return 操作类型匹配时为真
     */
    @Override
    public <T> boolean match(RuntimeContext<T> context) {
        return context.getOperateType() == OperateType.INSERT;
    }

    /**
     * 根据已定界的表名、字段和当前方言组装多行插入语句，实际参数由执行器绑定。
     *
     * @param context 已完成插件及条件解析的上下文
     * @param <T> 实体类型
     * @return 带占位符的语句
     */
    @Override
    public <T> String build(RuntimeContext<T> context) {
        return buildRows(context, Mode.VALUES);
    }

    /**
     * 控制一条语句中写入的行数和占位符布局，执行及回写由各方言负责。
     */
    public enum Mode {
        VALUES, JDBC_ROW, ORACLE_UNION
    }

    /**
     * 单次遍历有序字段生成列名及各行的值，按首行校验后续行的列名与顺序。
     * JDBC 批处理共用同一组占位符，Oracle 联合查询中空值以 SQL null 表示并跳过绑定。
     *
     * @param context 本次写入上下文，字段已包含插件补充的列
     * @param mode 驱动需要的写入布局
     * @return 插入语句，保留 SQL Server 生成键输出及末尾扩展
     * @throws AccessException 行列布局不一致或没有写入字段
     */
    public static String buildRows(RuntimeContext<?> context, Mode mode) {
        var fields = RuntimeContext.orderedFields(context.getInsertFields());
        if (fields.isEmpty()) throw new AccessException("写入至少需要一列");
        SQL insert = new SQL().INSERT_INTO(context.getDotTableName());
        if (mode == Mode.VALUES && DbType.SQL_SERVER.getDb().equals(context.getDbType())) {
            for (var field : context.getAutoIncrementList()) {
                insert.OUTPUT("inserted." + field.getEscapeColumnName());
            }
        }

        int width = 0;
        int firstGroup = fields.get(0).getGroup();
        for (var field : fields) {
            if (field.getGroup() != firstGroup) break;
            insert.INTO_COLUMNS(field.getEscapeColumnName());
            width++;
        }
        if (fields.size() % width != 0) throw new AccessException("各行写入列数量不一致");
        StringJoiner union = mode == Mode.ORACLE_UNION ? new StringJoiner(" union all ") : null;
        for (int row = 0; row < fields.size(); row += width) {
            int group = fields.get(row).getGroup();
            if (row > 0 && group == fields.get(row - 1).getGroup()) {
                throw new AccessException("各行写入列数量不一致");
            }
            SQL select = union == null ? null : new SQL();
            if (row > 0 && mode == Mode.VALUES) insert.ADD_ROW();
            for (int index = 0; index < width; index++) {
                var field = fields.get(row + index);
                var template = fields.get(index);
                if (field.getGroup() != group || !template.getColumnName().equals(field.getColumnName())) {
                    throw new AccessException("第 " + (row / width + 1) + " 行写入列与首行不一致");
                }
                String value = field.getPlaceHolder();
                if (select != null) {
                    boolean missing = field.getColumnValue() == null;
                    field.setSkipPsSet(missing);
                    select.SELECT((missing ? "null" : value) + " as " + field.getEscapeColumnName());
                } else if (mode == Mode.JDBC_ROW && row > 0) {
                    if (!template.getPlaceHolder().equals(value)) {
                        throw new AccessException("批处理占位符与首行不一致");
                    }
                } else {
                    insert.INTO_VALUES(value);
                }
            }
            if (select != null) union.add(select.FROM("dual").toString());
        }
        if (union != null) insert.INSERT_SELECT("(" + union + ")");
        return insert.LAST(context.getLastSql()).toString();
    }
}
