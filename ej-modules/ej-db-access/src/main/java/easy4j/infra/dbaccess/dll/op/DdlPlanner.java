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
package easy4j.infra.dbaccess.dll.op;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.DDLTableInfo;
import easy4j.infra.dbaccess.dll.idx.DDLIndexInfo;
import easy4j.infra.dbaccess.dll.idx.IndexType;
import easy4j.infra.dbaccess.dll.op.api.OpColumnConstraints;
import easy4j.infra.dbaccess.dll.op.api.OpDdlCreateTable;
import easy4j.infra.dbaccess.dll.op.impl.idx.AbstractOpDdlIndex;
import easy4j.infra.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import easy4j.infra.dbaccess.dll.op.meta.IndexInfoMetaInfo;
import easy4j.infra.dbaccess.dll.op.meta.PrimaryKeyMetadata;

import java.sql.DatabaseMetaData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static easy4j.infra.dbaccess.dll.op.DdlPlan.Kind.*;
import static easy4j.infra.dbaccess.dll.op.DdlPlan.Risk.*;

/**
 * 将期望模型和 JDBC 快照转换为统一结构，再比较表、列、主键、索引及注释。
 * 预览复用执行路径的方言生成器，并按是否能可靠生成 SQL 记录对应的风险。
 */
public final class DdlPlanner {
    /**
     * 提取类型声明中的长度、精度和小数位数。
     */
    private static final Pattern TYPE_ARGUMENTS = Pattern.compile(" *\\( *(\\d+) *(?:, *(\\d+) *)?\\)");
    /**
     * 匹配 JDBC 可能用括号包裹的字符串或数字默认值。
     */
    private static final Pattern SIMPLE_DEFAULT = Pattern.compile("(?is)^\\(+\\s*('(?:''|[^'])*'|[+-]?\\d+(?:\\.\\d+)?)\\s*\\)+$");

    /**
     * 限制该工具类被实例化。
     */
    private DdlPlanner() {
    }

    /**
     * 重新读取实际结构，并与模型对比。目标缺失时生成建表预览，遇到同名视图等对象时记录类型冲突。
     * 使用字段副本隔离方言推导类型时的写入。已有列、主键等变更放在差异中供人工检查。
     *
     * @param source 包含目标连接、方言和期望表模型的原始操作上下文
     * @return 模型与实际结构的只读差异计划
     * @throws IllegalStateException 缺少包含字段的表模型
     */
    public static DdlPlan preview(OpContext source) {
        DDLTableInfo model = source.getDdlTableInfo();
        if (model == null || model.getFieldInfoList() == null || model.getFieldInfoList().isEmpty()) {
            throw new IllegalStateException("DDL preview requires a table model with columns");
        }
        /*
         * 方言在推导类型时可能写入字段对象，例如把超长字符串调整为大对象。
         * 给渲染过程传入字段副本，避免这些写入扩散到调用方模型。
         */
        DDLTableInfo table = BeanUtil.copyProperties(model, DDLTableInfo.class);
        table.setFieldInfoList(model.getFieldInfoList().stream()
                .map(field -> BeanUtil.copyProperties(field, DDLFieldInfo.class)).toList());
        OpContext context = new OpContext().setConnection(source.getConnection()).setDataSource(source.getDataSource())
                .setDialect(source.getDialect()).setDbType(source.getDbType()).setDbVersion(source.getDbVersion())
                .setConnectionCatalog(source.getConnectionCatalog()).setConnectionSchema(source.getConnectionSchema())
                .setSchema(source.getSchema()).setTableName(table.getTableName())
                .setOpConfig(source.getOpConfig()).setDdlTableInfo(table);
        DdlMetadata.Snapshot snapshot = DdlMetadata.read(context, table.getTableName(), true);
        OpDdlCreateTable renderer = OpSelector.selectOpCreateTable(context);
        OpColumnConstraints columns = OpSelector.selectOpCC(context);
        Map<String, DDLFieldInfo> fields = fields(context, table);
        List<TableStructure.Column> desiredColumns = fields.entrySet().stream().map(entry -> {
            DDLFieldInfo field = entry.getValue();
            return new TableStructure.Column(entry.getKey(), type(columns.getDataType(field), null, null),
                    !field.isNotNull() && !field.isPrimary() && !field.isAutoIncrement(),
                    defaultExpression(columns.getDefaultExpression(field)), renderer.getFieldComments(field),
                    field.isAutoIncrement());
        }).toList();
        Map<String, DDLIndexInfo> definitions = desiredIndexes(context, table);
        TableStructure desired = new TableStructure(DdlMetadata.identity(context, table.getTableName()), "TABLE",
                renderer.getTableComments(), desiredColumns,
                DdlKeys.primary(table.getFieldInfoList()).stream().map(name -> DdlMetadata.columnName(context, name)).toList(),
                definitions.entrySet().stream().map(entry -> desiredIndex(context, entry.getKey(), entry.getValue())).toList());
        TableStructure actual = actual(snapshot, context.getDbType());
        if (actual == null) {
            return previewCreate(context, renderer, table, desired, fields.keySet());
        }
        if (!snapshot.isTable()) {
            return new DdlPlan(desired, actual, List.of(new DdlPlan.Change(OBJECT_TYPE, actual.identity().name(),
                    "Found " + actual.objectType() + " where a table is expected", REVIEW, List.of())));
        }

        List<DdlPlan.Change> changes = new ArrayList<>();
        Map<String, TableStructure.Column> actualColumns = new LinkedHashMap<>();
        actual.columns().forEach(column -> actualColumns.put(column.name(), column));
        Set<String> pendingColumns = new HashSet<>();
        for (TableStructure.Column wanted : desired.columns()) {
            TableStructure.Column found = actualColumns.remove(wanted.name());
            DDLFieldInfo field = fields.get(wanted.name());
            if (found == null) {
                changes.add(addColumn(context, renderer, field, wanted.name()));
                continue;
            }
            List<String> attributes = new ArrayList<>();
            if (!columns.sameDataType(found.type(), wanted.type())) {
                attributes.add("type " + found.type() + " -> " + wanted.type());
            }
            if (found.nullable() != null) compare(attributes, "nullable", found.nullable(), wanted.nullable());
            if (!found.autoIncrement() && !wanted.autoIncrement()) {
                compare(attributes, "default", found.defaultExpression(), wanted.defaultExpression());
            }
            compare(attributes, "auto increment", found.autoIncrement(), wanted.autoIncrement());
            if (!attributes.isEmpty()) {
                pendingColumns.add(wanted.name());
                changes.add(new DdlPlan.Change(ALTER_COLUMN, wanted.name(), String.join(", ", attributes), REVIEW, List.of()));
            }
            addCommentChange(changes, context, COLUMN_COMMENT, wanted.name(), found.comment(), wanted.comment(),
                    renderer.getFieldComment(field));
        }
        for (String extra : actualColumns.keySet()) {
            changes.add(new DdlPlan.Change(DROP_COLUMN, extra, "Column is absent from the model", DESTRUCTIVE, List.of()));
        }
        if (!desired.primaryKey().equals(actual.primaryKey())) {
            changes.add(new DdlPlan.Change(PRIMARY_KEY, desired.identity().name(),
                    "Primary key " + actual.primaryKey() + " -> " + desired.primaryKey(),
                    actual.primaryKey().isEmpty() ? REVIEW : DESTRUCTIVE, List.of()));
        }
        compareIndexes(context, desired, actual, definitions, fields.keySet(), pendingColumns, changes);
        addCommentChange(changes, context, TABLE_COMMENT, desired.identity().name(), actual.comment(), desired.comment(),
                renderer.getTableComment());
        return new DdlPlan(desired, actual, changes);
    }

    /**
     * 为传统自动 DDL 调用生成 SQL，目标表缺失时建表，表已存在时只补齐缺失列。
     * 每次调用读取最新的表和列信息，并同步到操作上下文。
     *
     * @param context 包含目标连接和期望表模型的操作上下文
     * @return 建表或补列脚本，没有需要生成的语句时为 {@code null}
     * @throws IllegalStateException 目标名称被普通表以外的对象占用
     */
    public static String automaticSql(OpContext context) {
        DDLTableInfo table = context.getDdlTableInfo();
        DdlMetadata.Snapshot snapshot = DdlMetadata.read(context, table.getTableName(), false);
        DdlMetadata.updateContext(context, snapshot);
        OpDdlCreateTable renderer = OpSelector.selectOpCreateTable(context);
        Map<String, DDLFieldInfo> fields = fields(context, table);
        if (snapshot.table() == null) return script(createStatements(renderer));
        if (!snapshot.isTable()) {
            throw new IllegalStateException("Expected a table at " + snapshot.identity() + " but found " + snapshot.table().getTableType());
        }
        snapshot.columns().forEach(column -> fields.remove(column.getColumnName()));
        return script(fields.entrySet().stream()
                .flatMap(entry -> addColumn(context, renderer, entry.getValue(), entry.getKey()).statements().stream()).toList());
    }

    /**
     * 按建表、附加注释、索引的顺序收集完整的建表语句。
     *
     * @param renderer 当前数据库方言的建表生成器
     * @return 按执行顺序排列的 SQL 语句列表
     */
    public static List<String> createStatements(OpDdlCreateTable renderer) {
        List<String> statements = createTableStatements(renderer);
        statements.addAll(renderer.getIndexList());
        return statements;
    }

    /**
     * 收集建表及方言单独生成的表、列注释语句，供后续按需追加索引。
     *
     * @param renderer 当前数据库方言的建表生成器
     * @return 可以继续追加语句的建表及注释列表
     */
    private static List<String> createTableStatements(OpDdlCreateTable renderer) {
        List<String> statements = new ArrayList<>();
        statements.add(renderer.getCreateTableDDL());
        List<String> comments = renderer.getCreateTableComments();
        if (comments != null) statements.addAll(comments);
        return statements;
    }

    /**
     * 略过空白项，并为每条有效语句补齐结束分号，再以换行拼接。
     *
     * @param statements 按执行顺序提供的 SQL 语句列表
     * @return 拼接后的 SQL 脚本，没有有效语句时为 {@code null}
     */
    public static String script(List<String> statements) {
        List<String> lines = statements.stream().filter(StrUtil::isNotBlank)
                .map(statement -> StrUtil.addSuffixIfNot(statement.trim(), ";")).toList();
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /**
     * 按方言要求的物理列顺序建立字段映射，键为转换并去除标识符引号后的列名。
     *
     * @param context 提供字段命名规则和标识符方言的操作上下文
     * @param table 需要建立索引的期望表模型
     * @return 按物理顺序保存的列名与字段定义映射
     * @throws IllegalArgumentException 多个字段解析为同一个列名
     */
    private static Map<String, DDLFieldInfo> fields(OpContext context, DDLTableInfo table) {
        Map<String, DDLFieldInfo> fields = new LinkedHashMap<>();
        for (DDLFieldInfo field : OpSelector.selectOpCT(context).orderColumns(table.getFieldInfoList())) {
            String name = DdlMetadata.columnName(context, field.getName());
            if (fields.putIfAbsent(name, field) != null) {
                throw new IllegalArgumentException("Duplicate DDL column: " + name);
            }
        }
        return fields;
    }

    /**
     * 生成新增列及其附加注释。包含非空、主键、唯一或自增属性时提示检查既有数据和约束。
     *
     * @param context 用于选取改表方言实现的操作上下文
     * @param renderer 用于生成字段注释的建表实现
     * @param field 待添加的模型字段
     * @param name 解析后的实际列名
     * @return 附带 SQL 和风险等级的新增列差异
     */
    private static DdlPlan.Change addColumn(OpContext context, OpDdlCreateTable renderer, DDLFieldInfo field, String name) {
        String sql = OpSelector.selectOpDdlAlter(context).addColumn(field);
        String comment = renderer.getFieldComment(field);
        List<String> statements = StrUtil.isBlank(comment) ? List.of(sql) : List.of(sql, comment);
        return new DdlPlan.Change(ADD_COLUMN, name, "Column is missing",
                field.isNotNull() || field.isPrimary() || field.isUnique() || field.isAutoIncrement() ? REVIEW : ADDITIVE,
                statements);
    }

    /**
     * 将 JDBC 原始元数据组装成可比较的实际结构，按序号整理列、主键和索引键。
     * 排除 JDBC 统计行和已确认承载主键的底层索引，避免重复比较同一约束。
     *
     * @param snapshot 最近一次读取的表元数据快照
     * @param dbType 用于识别主键底层索引命名的数据库类型
     * @return 统一的实际结构，目标缺失时为 {@code null}
     */
    private static TableStructure actual(DdlMetadata.Snapshot snapshot, String dbType) {
        if (snapshot.table() == null) return null;
        List<TableStructure.Column> columns = snapshot.columns().stream()
                .sorted(Comparator.comparingInt(DatabaseColumnMetadata::getOrdinalPosition))
                .map(column -> new TableStructure.Column(column.getColumnName(),
                        type(column.getTypeName(), column.getColumnSize(), column.getDecimalDigits()),
                        switch (column.getNullable()) {
                            case DatabaseMetaData.columnNullable -> true;
                            case DatabaseMetaData.columnNoNulls -> false;
                            default -> null;
                        }, defaultExpression(column.getColumnDef()), column.getRemarks(),
                        "YES".equalsIgnoreCase(column.getIsAutoincrement())))
                .toList();
        List<String> primary = snapshot.primaryKey().stream().sorted(Comparator.comparingInt(PrimaryKeyMetadata::getKeySeq))
                .map(PrimaryKeyMetadata::getColumnName).toList();
        String primaryName = snapshot.primaryKey().isEmpty() ? null : snapshot.primaryKey().get(0).getPkName();
        Map<String, List<IndexInfoMetaInfo>> rows = new LinkedHashMap<>();
        snapshot.indexes().stream().filter(row -> StrUtil.isNotBlank(row.getIndexName())
                        && row.getType() != DatabaseMetaData.tableIndexStatistic)
                .sorted(Comparator.comparing(IndexInfoMetaInfo::getIndexName).thenComparingInt(IndexInfoMetaInfo::getOrdinalPosition))
                .forEach(row -> rows.computeIfAbsent(row.getIndexName(), name -> new ArrayList<>()).add(row));
        List<TableStructure.Index> indexes = rows.entrySet().stream().map(entry -> {
            IndexInfoMetaInfo first = entry.getValue().get(0);
            return new TableStructure.Index(entry.getKey(), !first.isNonUnique(),
                    entry.getValue().stream().map(row -> new TableStructure.Index.Key(row.getColumnName(),
                            row.getAscOrDesc() == null ? null : "D".equalsIgnoreCase(row.getAscOrDesc()))).toList(),
                    first.getFilterCondition());
        }).filter(index -> !index.unique() || !DdlKeys.isPrimaryIndex(index.name(), primaryName, dbType)
                || !keys(index).equals(primary) || StrUtil.isNotBlank(index.predicate())).toList();
        return new TableStructure(snapshot.identity(), snapshot.isTable() ? "TABLE" : snapshot.table().getTableType(),
                snapshot.table().getRemarks(), columns, primary, indexes);
    }

    /**
     * 将显式索引和模型字段上声明的唯一键放入同一个索引映射，供实际结构对比。
     *
     * @param context 提供方言和标识符命名规则
     * @param table 提供显式索引和唯一键字段的表模型
     * @return 按处理顺序保存的索引名称和声明
     */
    private static Map<String, DDLIndexInfo> desiredIndexes(OpContext context, DDLTableInfo table) {
        Map<String, DDLIndexInfo> indexes = new LinkedHashMap<>();
        if (table.getDdlIndexInfoList() != null) {
            for (DDLIndexInfo index : table.getDdlIndexInfoList()) {
                putIndex(context, indexes, index);
            }
        }
        for (List<String> unique : DdlKeys.unique(table.getFieldInfoList(), context.getDbType())) {
            DDLIndexInfo definition = new DDLIndexInfo().setSchema(table.getSchema()).setTableName(table.getTableName())
                    .setKeys(unique.toArray(String[]::new)).setType(IndexType.UNIQUE);
            putIndex(context, indexes, definition);
        }
        return indexes;
    }

    /**
     * 校验索引至少有一个键，解析出有效名称后加入映射。同名的等效定义保留第一项。
     *
     * @param context 提供索引命名规则、连接和方言
     * @param indexes 需要追加索引定义的映射
     * @param index 待加入的索引定义
     * @throws IllegalArgumentException 索引没有键，或已有同名索引的定义不同
     */
    private static void putIndex(OpContext context, Map<String, DDLIndexInfo> indexes, DDLIndexInfo index) {
        if (index.getKeys() == null || index.getKeys().length == 0) {
            throw new IllegalArgumentException("DDL index requires at least one key: " + index.getName());
        }
        OpConfig config = context.getOpConfig();
        String rendered = config.escapeCn(AbstractOpDdlIndex.indexName(index, config), context.getConnection(), false);
        String name = context.getDialect().unescape(rendered);
        DDLIndexInfo previous = indexes.putIfAbsent(name, index);
        if (previous != null && !desiredIndex(context, name, previous).equals(desiredIndex(context, name, index))) {
            throw new IllegalArgumentException("Duplicate DDL index name: " + name);
        }
    }

    /**
     * 将模型索引转换成统一结构，按声明顺序保留索引键并填入唯一性。
     *
     * @param context 提供索引键名称转换规则
     * @param name 解析后的索引有效名称
     * @param index 模型声明的索引定义
     * @return 供结构比较的期望索引
     */
    private static TableStructure.Index desiredIndex(OpContext context, String name, DDLIndexInfo index) {
        return new TableStructure.Index(name, "UNIQUE".equalsIgnoreCase(AbstractOpDdlIndex.indexTypeName(index)),
                Arrays.stream(index.getKeys()).map(key -> new TableStructure.Index.Key(DdlMetadata.columnName(context, key), false)).toList(),
                null);
    }

    /**
     * 在目标表不存在时生成建表和注释语句，再追加可直接生成的简单索引。复杂索引另行记录为需审阅的差异。
     *
     * @param context 提供目标方言和索引生成器
     * @param renderer 生成建表和注释语句的方言实现
     * @param table 声明显式索引的表模型
     * @param desired 用来报告期望结构和表名的统一模型
     * @param columns 表模型中的有效列名集合
     * @return 实际结构为空的建表预览
     */
    private static DdlPlan previewCreate(OpContext context, OpDdlCreateTable renderer, DDLTableInfo table,
                                         TableStructure desired, Set<String> columns) {
        List<String> statements = createTableStatements(renderer);
        List<DdlPlan.Change> changes = new ArrayList<>();
        if (table.getDdlIndexInfoList() != null) {
            Map<String, DDLIndexInfo> indexes = new LinkedHashMap<>();
            table.getDdlIndexInfoList().forEach(index -> putIndex(context, indexes, index));
            indexes.forEach((name, definition) -> {
                TableStructure.Index index = desiredIndex(context, name, definition);
                if (simpleIndex(definition, index, columns)) {
                    statements.add(OpSelector.selectOpIndex(context).getIndexes(definition));
                } else {
                    changes.add(new DdlPlan.Change(ADD_INDEX, name, "Index definition requires review", REVIEW, List.of()));
                }
            });
        }
        changes.add(0, new DdlPlan.Change(CREATE_TABLE, desired.identity().name(),
                "Table is missing", ADDITIVE, statements));
        return new DdlPlan(desired, null, changes);
    }

    /**
     * 优先按名称匹配索引，再以唯一性和有序键定义复用等效的异名索引。
     * 缺失索引只有在定义简单且所引用的列无需先变更时才生成 SQL，多余索引和同名定义差异仅记入计划。
     *
     * @param context 提供索引 SQL 生成器的操作上下文
     * @param desired 期望表结构
     * @param actual 实际表结构
     * @param definitions 按有效名称保存的模型索引声明
     * @param columns 表模型中可用于构造简单索引的列名
     * @param pendingColumns 需人工检查修改的已有列名
     * @param changes 用于追加索引差异的计划列表
     */
    private static void compareIndexes(OpContext context, TableStructure desired, TableStructure actual,
                                       Map<String, DDLIndexInfo> definitions, Set<String> columns, Set<String> pendingColumns,
                                       List<DdlPlan.Change> changes) {
        List<TableStructure.Index> remaining = new ArrayList<>(actual.indexes());
        for (TableStructure.Index wanted : desired.indexes()) {
            TableStructure.Index named = remaining.stream().filter(index -> index.name().equals(wanted.name())).findFirst().orElse(null);
            if (named != null) {
                remaining.remove(named);
                if (!sameIndex(wanted, named)) {
                    changes.add(new DdlPlan.Change(ALTER_INDEX, wanted.name(), "Index definition differs", REVIEW, List.of()));
                }
                continue;
            }
            TableStructure.Index equivalent = actual.indexes().stream().filter(index -> sameIndex(wanted, index)).findFirst().orElse(null);
            if (equivalent != null) {
                remaining.remove(equivalent);
                continue;
            }
            DDLIndexInfo definition = definitions.get(wanted.name());
            List<String> sql = simpleIndex(definition, wanted, columns) && keys(wanted).stream().noneMatch(pendingColumns::contains)
                    ? List.of(OpSelector.selectOpIndex(context).getIndexes(definition)) : List.of();
            changes.add(new DdlPlan.Change(ADD_INDEX, wanted.name(),
                    sql.isEmpty() ? "Missing index requires review of its definition or column changes" : "Index is missing",
                    sql.isEmpty() || wanted.unique() ? REVIEW : ADDITIVE, sql));
        }
        for (TableStructure.Index extra : remaining) {
            changes.add(new DdlPlan.Change(DROP_INDEX, extra.name(), "Index is absent from the model", DESTRUCTIVE, List.of()));
        }
    }

    /**
     * 按索引键的定义顺序提取列名或表达式。
     *
     * @param index 待提取键名称的统一索引结构
     * @return 按定义顺序排列的索引键表达式
     */
    private static List<String> keys(TableStructure.Index index) {
        return index.keys().stream().map(TableStructure.Index.Key::expression).toList();
    }

    /**
     * 判断当前预览能否用通用索引生成器处理该定义。只有支持的索引类型且键均对应模型列时才视为简单索引。
     *
     * @param definition 模型中的原始索引声明，用于检查方法、类型和附加参数
     * @param wanted 索引的统一结构，用于判断唯一性和提取有效键名
     * @param columns 表模型的有效列名集合
     * @return 当前预览能够渲染该索引定义时返回 {@code true}
     */
    private static boolean simpleIndex(DDLIndexInfo definition, TableStructure.Index wanted, Set<String> columns) {
        return StrUtil.isBlank(definition.getUsing())
                && (definition.getArgs() == null || definition.getArgs().length == 0)
                && (StrUtil.isBlank(definition.getIndexTypeName()) || wanted.unique())
                && (definition.getType() == null || definition.getType().name().endsWith("BTREE") || wanted.unique())
                && columns.containsAll(keys(wanted));
    }

    /**
     * 比较期望和实际索引的唯一性与有序键，为驱动未提供排序方向的键按升序处理。带过滤条件的实际索引视为不同定义。
     *
     * @param wanted 模型期望的索引
     * @param found 驱动读取的实际索引
     * @return 比较范围内两者定义等效时返回 {@code true}
     */
    private static boolean sameIndex(TableStructure.Index wanted, TableStructure.Index found) {
        List<TableStructure.Index.Key> foundKeys = found.keys().stream()
                .map(key -> new TableStructure.Index.Key(key.expression(), Boolean.TRUE.equals(key.descending()))).toList();
        return wanted.unique() == found.unique() && wanted.keys().equals(foundKeys) && StrUtil.isBlank(found.predicate());
    }

    /**
     * 将模型中显式提供且与实际值不同的注释追加到计划。
     * 方言没有对应 SQL，或 SQL Server 已有扩展属性需要更新时，保留差异供人工检查。
     *
     * @param changes 需要追加差异的计划列表
     * @param context 用于判断注释 SQL 适用性的方言上下文
     * @param kind 表注释或列注释的变更类型
     * @param name 被注释的表名或列名
     * @param actual 元数据中的当前注释
     * @param desired 模型中期望的注释
     * @param sql 渲染器提供的注释 SQL，缺少实现时可以为空
     */
    private static void addCommentChange(List<DdlPlan.Change> changes, OpContext context, DdlPlan.Kind kind, String name,
                                         String actual, String desired, String sql) {
        if (StrUtil.isBlank(desired) || Objects.equals(actual, desired)) return;
        boolean available = StrUtil.isNotBlank(sql)
                && (!DbType.SQL_SERVER.getDb().equals(context.getDbType()) || StrUtil.isBlank(actual));
        changes.add(new DdlPlan.Change(kind, name, "Comment differs from the model", available ? ADDITIVE : REVIEW,
                available ? List.of(sql) : List.of()));
    }

    /**
     * 在属性值不同时生成一条从当前值到期望值的说明。
     *
     * @param attributes 用于追加说明的属性差异列表
     * @param attribute 要描述的属性名称
     * @param actual 数据库属性的当前值
     * @param desired 模型属性的期望值
     */
    private static void compare(List<String> attributes, String attribute, Object actual, Object desired) {
        if (!Objects.equals(actual, desired)) attributes.add(attribute + " " + actual + " -> " + desired);
    }

    /**
     * 规范化用于对比的默认值。处理空值、常见字面量类型转换和部分 JDBC 驱动添加的括号。
     *
     * @param expression 数据库或方言生成器提供的默认值表达式
     * @return 可用于比较的默认表达式，无有效默认值时为 {@code null}
     */
    private static String defaultExpression(String expression) {
        if (StrUtil.isBlank(expression) || "NULL".equalsIgnoreCase(expression.trim())) return null;
        String value = expression.trim().replaceFirst("(?i)^('(?:''|[^'])*')::[\\w ]+$", "$1");
        var wrapped = SIMPLE_DEFAULT.matcher(value);
        if (wrapped.matches()) value = wrapped.group(1);
        return value.startsWith("'") ? value : value.replaceAll("(?i)^CURRENT_TIMESTAMP\\(\\)$", "CURRENT_TIMESTAMP");
    }

    /**
     * 统一 JDBC 和方言生成器对常见类型使用的别名，并为字符、二进制和定点数类型保留相关参数。
     * PostgreSQL 驱动以 BPCHAR 报告定长字符列，需保留长度后再与模型中的 CHAR 比较。
     *
     * @param type 原始类型名或带参数的类型声明
     * @param size 从元数据读取的列长度或精度，未知时为空
     * @param scale 从元数据读取的小数位数，未知时为空
     * @return 规范化后的类型描述，未提供类型时为 {@code null}
     */
    private static String type(String type, Integer size, Integer scale) {
        if (type == null) return null;
        String normalized = type.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        var arguments = TYPE_ARGUMENTS.matcher(normalized);
        if (arguments.find()) {
            size = Integer.valueOf(arguments.group(1));
            scale = arguments.group(2) == null ? null : Integer.valueOf(arguments.group(2));
            normalized = arguments.replaceFirst("");
        }
        normalized = switch (normalized) {
            case "CHARACTER VARYING", "VARCHAR2" -> "VARCHAR";
            case "CHARACTER", "BPCHAR" -> "CHAR";
            case "BINARY VARYING" -> "VARBINARY";
            case "NATIONAL CHARACTER VARYING", "NVARCHAR2" -> "NVARCHAR";
            case "INT", "INT4", "SERIAL" -> "INTEGER";
            case "INT8", "BIGSERIAL" -> "BIGINT";
            case "INT2", "SMALLSERIAL" -> "SMALLINT";
            case "NUMERIC", "DEC", "NUMBER" -> "DECIMAL";
            case "CHARACTER LARGE OBJECT" -> "CLOB";
            case "BINARY LARGE OBJECT" -> "BLOB";
            case "FLOAT8" -> "DOUBLE PRECISION";
            case "BOOL" -> "BOOLEAN";
            default -> normalized;
        };
        return switch (normalized) {
            case "VARCHAR", "CHAR", "NVARCHAR", "NCHAR", "VARBINARY", "BINARY" ->
                    size == null || size <= 0 ? normalized : normalized + "(" + size + ")";
            case "DECIMAL" -> size == null || size <= 0 ? normalized
                    : normalized + "(" + size + "," + (scale == null ? 0 : scale) + ")";
            default -> normalized;
        };
    }
}
