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
package easy4j.infra.dbaccess.dll.op.impl.al;

import io.github.lbkones.pure.collection.Pair;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.DDLTableInfo;
import easy4j.infra.dbaccess.dll.op.DdlMetadata;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.OpSelector;
import easy4j.infra.dbaccess.dll.op.api.OpColumnConstraints;
import easy4j.infra.dbaccess.dll.op.api.OpDdlAlter;
import easy4j.infra.dbaccess.dll.op.api.OpSqlCommands;
import easy4j.infra.dbaccess.dll.op.meta.TableMetadata;
import lombok.Getter;
import org.checkerframework.checker.nullness.qual.Nullable;

import java.sql.Connection;
import java.util.List;
import java.util.Map;

/**
 * 提供新增、移除和重命名字段及删除表的公共实现。标识符按当前方言和目标模式生成。
 *
 * @author bokun.li
 */
@Getter
public abstract class AbstractOpDdlAlter implements OpDdlAlter {
    public static final String TABLE_NAME = "table_name";
    public static final String COLUMN_CONSTRAINT = "column_constraint";
    public static final String COLUMN_NAME = "column_name";
    public static final String NEW_COLUMN_NAME = "new_column_name";

    OpContext opContext;

    public final String addColumnTemplate = "alter table [" + TABLE_NAME + "] add column [" + COLUMN_CONSTRAINT + "]";
    public final String dropColumnTemplate = "alter table [" + TABLE_NAME + "] drop column [" + COLUMN_CONSTRAINT + "]";
    public final String renameColumnTemplate = "alter table [" + TABLE_NAME + "] rename column [" + COLUMN_NAME + "] TO [" + NEW_COLUMN_NAME + "]";
    public final String dropTableTemplate = "drop table if exists [" + TABLE_NAME + "]";

    public static final Map<String, String> COLUMN_MAP = MapUtil.newHashMap();
    public final Map<String, String> EXT_MAP = MapUtil.newHashMap();

    static {
        COLUMN_MAP.put(TABLE_NAME, TABLE_NAME);
        COLUMN_MAP.put(COLUMN_CONSTRAINT, COLUMN_CONSTRAINT);
        COLUMN_MAP.put(COLUMN_NAME, COLUMN_NAME);
        COLUMN_MAP.put(NEW_COLUMN_NAME, NEW_COLUMN_NAME);
    }

    /**
     * 设置后续 SQL 生成和执行的上下文。
     *
     * @param opContext 提供连接、方言、目标模式和表模型的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 为加列模板填入目标限定表名和完整列定义。
     *
     * @param fieldInfo 需要新增的字段模型
     * @return 加列模板参数
     */
    public Map<String, String> getAddColumnSegmentMap(DDLFieldInfo fieldInfo) {
        OpContext opContext1 = getOpContext();
        OpConfig opConfig = opContext1.getOpConfig();
        Map<@Nullable String, @Nullable String> resMap = MapUtil.newHashMap();
        resMap.put(TABLE_NAME, obtainTableName());
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext1);
        String columnConstraints = opColumnConstraints.getCreateColumnSql(fieldInfo);
        resMap.put(COLUMN_CONSTRAINT, columnConstraints);
        return resMap;
    }

    /**
     * 生成新增字段的 SQL 语句。
     *
     * @param fieldInfo 要添加到当前表的字段定义
     * @return 新增字段的 SQL
     */
    @Override
    public String addColumn(DDLFieldInfo fieldInfo) {
        String addColumnTemplate1 = getAddColumnTemplate();
        return this.getOpContext().getOpConfig().patchStrWithTemplate(fieldInfo, addColumnTemplate1, COLUMN_MAP, EXT_MAP, this::getAddColumnSegmentMap);
    }

    /**
     * 为删列模板填入目标限定表名及列标识符。
     *
     * @param fieldInfo 提供要删除的列名的字段定义
     * @return 删列模板参数
     */
    public Map<String, String> getRemoveColumnSegmentMap(DDLFieldInfo fieldInfo) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Connection connection = this.getOpContext().getConnection();
        Map<@Nullable String, @Nullable String> resMap = MapUtil.newHashMap();
        resMap.put(TABLE_NAME, obtainTableName());
        resMap.put(COLUMN_CONSTRAINT, opConfig.getColumnNameAndEscape(fieldInfo.getName(), connection, false));
        return resMap;
    }

    /**
     * 按目标模式和表名分别转义，保留显式引用的标识符。
     *
     * @return 可用于当前表改表语句的 SQL 限定名
     */
    private String obtainTableName() {
        OpContext opContext1 = getOpContext();
        DDLTableInfo table = opContext1.getDdlTableInfo();
        return opContext1.getOpConfig().qualifiedTableName(opContext1.getSchema(), opContext1.getTableName(),
                opContext1.getConnection(), table != null && table.isEscapeTableName());
    }

    /**
     * 根据方言模板生成删列语句。
     *
     * @param fieldInfo 提供要删除的列名的字段定义
     * @return 删列 SQL
     */
    @Override
    public String removeColumn(DDLFieldInfo fieldInfo) {
        String dropColumnTemplate1 = getDropColumnTemplate();
        return this.getOpContext().getOpConfig().patchStrWithTemplate(fieldInfo, dropColumnTemplate1, COLUMN_MAP, EXT_MAP, this::getRemoveColumnSegmentMap);
    }

    /**
     * 按旧列名在模型中查找字段，并为方言模板准备新旧列名、限定表名和列定义。
     *
     * @param newName 旧列名和目标列名组成的键值对
     * @return 重命名列所需的模板参数
     * @author bokun.li
     */
    public Map<String, String> getRenameColumnNameSegmentMap(Pair<String, String> newName) {
        OpContext opContext1 = getOpContext();
        OpConfig opConfig = opContext1.getOpConfig();
        String oldName = newName.getKey();
        Map<@Nullable String, @Nullable String> resMap = MapUtil.newHashMap();
        Connection connection = opContext1.getConnection();
        resMap.put(TABLE_NAME, obtainTableName());
        resMap.put(COLUMN_NAME, opConfig.getColumnNameAndEscape(oldName, connection, false));
        resMap.put(NEW_COLUMN_NAME, opConfig.getColumnNameAndEscape(newName.getValue(), connection, false));
        DDLTableInfo ddlTableInfo = opContext1.getDdlTableInfo();
        List<DDLFieldInfo> fieldInfoList = ddlTableInfo.getFieldInfoList();
        CheckUtils.notNull(fieldInfoList, "the fieldInfoList is should not empty!");
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext1);
        String columnConstraints = "";
        boolean exist = false;
        for (DDLFieldInfo ddlFieldInfo : fieldInfoList) {
            String name = ddlFieldInfo.getName();
            if (StrUtil.equals(oldName, name)) {
                exist = true;
                columnConstraints = opColumnConstraints.getCreateColumnSql(ddlFieldInfo);
                break;
            }
        }
        if (!exist) {
            throw new EasyException(String.format("the field %s is not exists in %s", oldName, obtainTableName()));
        }
        String trim = StrUtil.trim(columnConstraints.replaceFirst(oldName, ""));
        resMap.put(COLUMN_CONSTRAINT, trim);
        return resMap;
    }

    /**
     * 根据方言模板生成列重命名语句。
     *
     * @param oldName 表模型中的当前列名
     * @param newColumnName 重命名后的列名
     * @return 重命名列所需的 SQL
     */
    @Override
    public String renameColumnName(String oldName, String newColumnName) {
        return this.getOpContext()
                .getOpConfig()
                .patchStrWithTemplate(new Pair<>(oldName, newColumnName), getRenameColumnTemplate(), COLUMN_MAP, EXT_MAP, this::getRenameColumnNameSegmentMap);
    }

    /**
     * 提供供方言扩展的约束重命名入口。
     *
     * @param newConstraintName 重命名后的约束名
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String renameConstraintName(String newConstraintName) {
        return null;
    }

    /**
     * 提供供方言扩展的表重命名入口。
     *
     * @param newTableName 重命名后的表名
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String renameTableName(String newTableName) {
        return null;
    }

    /**
     * 提供供方言扩展的模式变更入口。
     *
     * @param schemaNewName 期望的新模式名称
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String setSchemaNewName(String schemaNewName) {
        return null;
    }

    /**
     * 提供供方言扩展的表空间变更入口。
     *
     * @param newTableSpaceName 期望的新表空间名称
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String setNewTableSpace(String newTableSpaceName) {
        return null;
    }

    /**
     * 根据目标模式和表名生成删表模板中的限定表名。
     *
     * @param tableName 待删除的表名
     * @return 删表模板参数
     */
    public Map<String, String> getDropTableMap(String tableName) {
        Map<@Nullable String, @Nullable String> res = MapUtil.newHashMap();
        OpContext opContext1 = this.getOpContext();
        OpConfig opConfig = opContext1.getOpConfig();
        Connection connection = opContext1.getConnection();
        res.put(TABLE_NAME, opConfig.qualifiedTableName(opContext1.getSchema(), tableName, connection, false));
        return res;
    }

    /**
     * 生成指定表的删表语句。执行前按目录、模式和表名确认目标为普通表。
     *
     * @param tableName 目标模式内要删除的表名
     * @param isExe 为 {@code true} 时对已确认存在的普通表执行删表语句
     * @return 按方言生成的删表 SQL
     */
    @Override
    public String dropTableIfExists(String tableName, boolean isExe) {
        OpContext opContext1 = this.getOpContext();
        String s = this.getOpContext().getOpConfig().patchStrWithTemplate(tableName, this.getDropTableTemplate(), COLUMN_MAP, EXT_MAP, this::getDropTableMap);
        if (isExe && DdlMetadata.isTable(DdlMetadata.findTable(opContext1, tableName))) {
            OpSelector.selectOpSqlCommands(opContext1).exeDDLStr(s);
        }
        return s;
    }

    /**
     * 读取目标目录和模式中的普通表，为每张表生成删表语句。
     *
     * @param isExe 为 {@code true} 时依次执行本次生成的语句
     * @return 目标范围内的删表语句列表
     */
    @Override
    public List<String> dropALlTableIfExists(boolean isExe) {
        OpContext opContext1 = this.getOpContext();
        List<TableMetadata> allTableInfoByTableType = DdlMetadata.tables(opContext1, null, new String[]{"TABLE", "BASE TABLE"});
        List<String> res = ListTs.newList();
        if (ListTs.isNotEmpty(allTableInfoByTableType)) {
            for (TableMetadata tableMetadata : allTableInfoByTableType) {
                String s = this.getOpContext()
                        .getOpConfig()
                        .patchStrWithTemplate(tableMetadata.getTableName(), this.getDropTableTemplate(), COLUMN_MAP, EXT_MAP, this::getDropTableMap);
                res.add(s);
            }
            OpSqlCommands opSqlCommands = OpSelector.selectOpSqlCommands(this.getOpContext());
            if (isExe) {
                for (String re : res) {
                    if (StrUtil.isNotBlank(re)) {
                        opSqlCommands.exeDDLStr(re);
                    }
                }
            }
        }
        return res;
    }
}
