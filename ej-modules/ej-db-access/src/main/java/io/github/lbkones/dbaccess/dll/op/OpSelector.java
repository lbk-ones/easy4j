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
package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.dbaccess.dialect.DatabaseVariant;
import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.op.api.*;
import io.github.lbkones.dbaccess.dll.op.impl.al.*;
import io.github.lbkones.dbaccess.dll.op.impl.cc.*;
import io.github.lbkones.dbaccess.dll.op.impl.ct.*;
import io.github.lbkones.dbaccess.dll.op.impl.tc.*;
import io.github.lbkones.dbaccess.dll.op.impl.idx.CommonOpDdlIndexImpl;
import io.github.lbkones.dbaccess.dll.op.impl.sc.OpSqlCommandsImpl;

import java.util.Comparator;
import java.util.List;

/**
 * 统一选择本次 DDL 操作的实现。基础实现仅作为匹配原型共享，绑定上下文的实例逐次创建。
 * 产品提供者可以单独覆盖某项操作，其余操作仍由基础方言处理。
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class OpSelector {

    private static final List<OpColumnConstraints> columnConstraintsList = ListTs.newLinkedList();
    private static final List<OpTableConstraints> tableConstraintsList = ListTs.newLinkedList();
    private static final List<OpDdlCreateTable> createTableList = ListTs.newLinkedList();
    private static final List<OpSqlCommands> opSqlCommandsList = ListTs.newLinkedList();
    private static final List<OpDdlIndex> opDdlIndicesList = ListTs.newLinkedList();
    private static final List<OpDdlAlter> opDdlAlterList = ListTs.newLinkedList();

    static {
        columnConstraintsList.add(new MysqlOpColumnConstraints());
        columnConstraintsList.add(new H2OpColumnConstraints());
        columnConstraintsList.add(new SQLiteOpColumnConstraints());
        columnConstraintsList.add(new OracleOpColumnConstraints());
        columnConstraintsList.add(new PgOpColumnConstraints());
        columnConstraintsList.add(new SqlServerOpColumnConstraints());
        columnConstraintsList.add(new DB2OpColumnConstraints());
        columnConstraintsList.sort(Comparator.comparingInt(IOpContext::getSort));

        tableConstraintsList.add(new H2OpTableConstraints());
        tableConstraintsList.add(new SQLiteOpTableConstraints());
        tableConstraintsList.add(new MysqlOpTableConstraints());
        tableConstraintsList.add(new OracleOpTableConstraints());
        tableConstraintsList.add(new PgOpTableConstraints());
        tableConstraintsList.add(new SqlServerOpTableConstraints());
        tableConstraintsList.add(new Db2TableConstraints());
        tableConstraintsList.sort(Comparator.comparingInt(IOpContext::getSort));

        createTableList.add(new H2OpDdlCreateTable());
        createTableList.add(new SQLiteOpDdlCreateTable());
        createTableList.add(new MysqlOpDdlCreateTable());
        createTableList.add(new OracleOpDdlCreateTable());
        createTableList.add(new PgOpDdlCreateTable());
        createTableList.add(new SqlServerOpDdlCreateTable());
        createTableList.add(new Db2OpDdlCreateTable());
        createTableList.sort(Comparator.comparingInt(IOpContext::getSort));


        opSqlCommandsList.add(new OpSqlCommandsImpl());
        opSqlCommandsList.sort(Comparator.comparingInt(IOpContext::getSort));

        opDdlIndicesList.add(new CommonOpDdlIndexImpl());
        opDdlIndicesList.sort(Comparator.comparingInt(IOpContext::getSort));


        opDdlAlterList.add(new MysqlOpDdlAlter());
        opDdlAlterList.add(new OracleOpDdlAlter());
        opDdlAlterList.add(new PgOpDdlAlter());
        opDdlAlterList.add(new H2OpDdlAlter());
        opDdlAlterList.add(new SQLiteOpDdlAlter());
        opDdlAlterList.add(new Db2OpDdlAlter());
        opDdlAlterList.add(new SqlServerOpDdlAlter());
        opDdlAlterList.sort(Comparator.comparingInt(IOpContext::getSort));
    }

    /**
     * 优先创建当前产品提供的操作，未覆盖时按原有顺序选择基础实现。
     * 只向本次创建的对象注入连接上下文，避免多个请求互相覆盖。
     *
     * @param type 调用方需要的操作接口
     * @param candidates 已按优先级排序的基础实现原型
     * @param context 当前数据库操作上下文，不能为空
     * @param <T> 同时支持上下文绑定和方言匹配的操作类型
     * @return 已绑定上下文的独立操作实例
     * @throws EasyException 未找到匹配的操作
     */
    private static <T extends IOpContext & IOpMatch> T select(Class<T> type, List<T> candidates, OpContext context) {
        CheckUtils.notNull(context, "opContext");
        DatabaseVariant variant = DatabaseVariants.get(context.getDbType());
        if (variant != null) {
            T operation = type.cast(variant.createOperation(type));
            if (operation != null) {
                operation.setOpContext(context);
                return operation;
            }
        }
        for (T candidate : candidates) {
            if (candidate.match(context)) {
                T operation = type.cast(ReflectUtil.newInstance(candidate.getClass()));
                operation.setOpContext(context);
                return operation;
            }
        }
        throw EasyException.wrap(BusCode.A00047, "opContext");
    }

    /**
     * 选择当前数据库的列约束实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的列约束实现
     */
    public static OpColumnConstraints selectOpCC(OpContext opContext) {
        return select(OpColumnConstraints.class, columnConstraintsList, opContext);
    }

    /**
     * 选择当前数据库的表约束实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的表约束实现
     */
    public static OpTableConstraints selectOpCT(OpContext opContext) {
        return select(OpTableConstraints.class, tableConstraintsList, opContext);
    }

    /**
     * 选择当前数据库的建表实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的建表实现
     */
    public static OpDdlCreateTable selectOpCreateTable(OpContext opContext) {
        return select(OpDdlCreateTable.class, createTableList, opContext);
    }

    /**
     * 选择当前数据库的 SQL 执行实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的 SQL 执行实现
     */
    public static OpSqlCommands selectOpSqlCommands(OpContext opContext) {
        return select(OpSqlCommands.class, opSqlCommandsList, opContext);
    }

    /**
     * 选择当前数据库的索引实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的索引实现
     */
    public static OpDdlIndex selectOpIndex(OpContext opContext) {
        return select(OpDdlIndex.class, opDdlIndicesList, opContext);
    }

    /**
     * 选择当前数据库的表结构变更实现。
     *
     * @param opContext 包含实际产品、连接和表模型的非空上下文
     * @return 仅供当前上下文使用的表结构变更实现
     */
    public static OpDdlAlter selectOpDdlAlter(OpContext opContext) {
        return select(OpDdlAlter.class, opDdlAlterList, opContext);
    }
}
