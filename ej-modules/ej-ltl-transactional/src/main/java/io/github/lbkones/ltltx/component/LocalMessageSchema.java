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
package io.github.lbkones.ltltx.component;

import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.pure.core.Assert;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * 在业务数据源的当前模式中管理本地消息表。
 * 新安装执行对应方言脚本，已有表只校验字段和检查索引，多实例启动时重新检查 DDL 的实际结果。
 */
final class LocalMessageSchema {
    private static final String TABLE = "sys_local_message";
    private static final Set<String> COLUMNS = Set.of(
            "msg_id", "business_key", "content", "max_retries", "status", "created_at", "updated_at",
            "error_message", "topic", "delivery_attempts", "next_attempt_at", "lease_until", "claim_token");
    private static final Map<String, String> INDEXES = Map.of(
            "idx_ltl_ready", "status, next_attempt_at, created_at, msg_id",
            "idx_ltl_lease", "status, lease_until, msg_id",
            "idx_ltl_sent", "status, updated_at, msg_id");

    /**
     * 限制实例创建，表结构检查通过静态入口执行。
     */
    private LocalMessageSchema() {
    }

    /**
     * 在独立 DDL 连接中检查或建立表结构。操作发生在业务事务之外。
     *
     * @param dataSource 业务与发件共用的数据源
     * @param orm 用于执行模块脚本的 Easy4j ORM
     * @param allowDdl 是否允许自动建表和补齐投递索引
     * @throws SQLException 无法读取 JDBC 标识符存储方式
     */
    static void initialize(DataSource dataSource, IDBAccess orm, boolean allowDdl) throws SQLException {
        try (DynamicDDL ddl = new DynamicDDL(dataSource)) {
            OpContext context = ddl.getContext();
            String table = context.getConnection().getMetaData().storesUpperCaseIdentifiers()
                    ? TABLE.toUpperCase(Locale.ROOT) : TABLE;
            if (!DdlMetadata.isTable(DdlMetadata.findTable(context, table))) {
                Assert.state(allowDdl, "本地消息表 sys_local_message 不存在，请先执行对应方言的初始化脚本");
                String script = "db/lt/" + context.getDbType() + ".sql";
                Assert.state(new ClassPathResource(script).exists(), "当前数据库缺少本地消息表脚本 {}", script);
                apply(() -> {
                    try {
                        orm.runScript(context.getConnection(), null, List.of(script), false);
                    } catch (IOException failure) {
                        throw new IllegalStateException("无法读取本地消息表脚本 " + script, failure);
                    }
                }, () -> DdlMetadata.isTable(DdlMetadata.findTable(context, table)));
            }
            var metadata = DdlMetadata.read(context, table, allowDdl);
            Set<String> existing = metadata.columns().stream()
                    .map(column -> column.getColumnName().toLowerCase(Locale.ROOT))
                    .collect(Collectors.toSet());
            Assert.state(existing.containsAll(COLUMNS), "sys_local_message 字段与当前版本不一致，请核对方言脚本");
            List<String> primaryKey = metadata.primaryKey().stream().map(PrimaryKeyMetadata::getColumnName).toList();
            Assert.state(primaryKey.size() == 1 && "msg_id".equalsIgnoreCase(primaryKey.get(0)),
                    "sys_local_message 必须使用 msg_id 作为主键");
            if (allowDdl) {
                for (var index : INDEXES.entrySet()) {
                    if (!hasIndex(metadata, index.getKey())) {
                        String sql = "create index " + index.getKey() + " on " + TABLE + " (" + index.getValue() + ")";
                        apply(() -> ddl.exeDDLStr(sql),
                                () -> hasIndex(DdlMetadata.read(context, table, true), index.getKey()));
                    }
                }
            }
        }
    }

    /**
     * 执行一条初始化操作。另一实例抢先完成相同 DDL 时继续初始化，其他异常原样传播。
     *
     * @param operation 创建表或索引的操作
     * @param exists 查询目标对象是否已经存在
     */
    private static void apply(Runnable operation, BooleanSupplier exists) {
        try {
            operation.run();
        } catch (ScriptStatementFailedException failure) {
            /*
             * 多个应用进程可以同时启动。只有数据库元数据明确显示目标存在时才接受并发结果。
             */
            if (!exists.getAsBoolean()) throw failure;
        }
    }

    /**
     * 查找当前模式中属于消息表的指定索引。
     *
     * @param metadata 读取了索引的消息表元数据
     * @param indexName 模块约定的索引名
     * @return 是否找到该索引
     */
    private static boolean hasIndex(DdlMetadata.Snapshot metadata, String indexName) {
        return metadata.indexes().stream()
                .anyMatch(index -> indexName.equalsIgnoreCase(index.getIndexName()));
    }
}
