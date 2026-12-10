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
package easy4j.infra.dbaccess.dll.op.impl.ct;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.google.common.collect.Maps;
import easy4j.infra.common.annotations.Desc;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.header.CheckUtils;
import easy4j.infra.common.utils.ListTs;
import easy4j.infra.common.utils.SP;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.DDLTableInfo;
import easy4j.infra.dbaccess.dll.idx.DDLIndexInfo;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.OpSelector;
import easy4j.infra.dbaccess.dll.op.api.OpColumnConstraints;
import easy4j.infra.dbaccess.dll.op.api.OpDdlCreateTable;
import easy4j.infra.dbaccess.dll.op.api.OpDdlIndex;
import easy4j.infra.dbaccess.dll.op.api.OpTableConstraints;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import org.checkerframework.checker.nullness.qual.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 提供按方言模板渲染建表语句、附加注释及索引的公共逻辑。
 *
 * @author bokun.li
 */
@Getter
public abstract class AbstractOpDdlCreateTable implements OpDdlCreateTable {

    private OpContext opContext;

    /*
     * 登记当前模板支持的占位符名称。
     */
    private static final Map<String, String> FIELD_MAP = Maps.newHashMap();
    /*
     * 保存方言额外提供的模板值，同名值优先于从模型提取的值。
     */
    private final Map<String, String> extParamMap = Maps.newHashMap();

    public static final String CREATE_DEFINITION = "CREATE_DEFINITION";
    public static final String TABLE_OPTIONS = "TABLE_OPTIONS";
    public static final String PARTITION_OPTIONS = "PARTITION_OPTIONS";
    public static final String TEMPORARY = "TEMPORARY";
    public static final String IF_NOT_EXIST = "IF_NOT_EXIST";
    public static final String TABLE_NAME = "TABLE_NAME";
    public static final String UN_LOGGED = "UN_LOGGED";

    static {
        FIELD_MAP.put(CREATE_DEFINITION, CREATE_DEFINITION);
        FIELD_MAP.put(TABLE_OPTIONS, TABLE_OPTIONS);
        FIELD_MAP.put(PARTITION_OPTIONS, PARTITION_OPTIONS);
        FIELD_MAP.put(TEMPORARY, TEMPORARY);
        FIELD_MAP.put(IF_NOT_EXIST, IF_NOT_EXIST);
        FIELD_MAP.put(TABLE_NAME, TABLE_NAME);
        FIELD_MAP.put(UN_LOGGED, UN_LOGGED);
    }


    /**
     * 返回用于生成建表语句的公共 SQL 模板。
     *
     * @return 包含表名、列定义和表属性占位符的模板
     */
    public String getTemplate() {

        return "create [" + TEMPORARY + "] [" + UN_LOGGED + "] table [" + IF_NOT_EXIST + "] [" + TABLE_NAME + "](\n" +
                "   [" + CREATE_DEFINITION + "]\n" +
                ")\n" +
                "[" + TABLE_OPTIONS + "]\n" +
                "[" + PARTITION_OPTIONS + "]";
    }

    /**
     * 添加或注册建表模板的可选参数。
     *
     * @param field 占位符名称
     * @param value 对应的 SQL 片段
     * @author bokun.li
     */
    public void put(String field, String value) {
        FIELD_MAP.putIfAbsent(field, field);
        extParamMap.putIfAbsent(field, value);
    }

    /**
     * 绑定建表和索引生成所需的连接、方言及表结构。
     *
     * @param opContext 当前建表操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 生成建表模板所需的限定表名、列定义、表级约束及方言属性。
     * 输出列定义期间暂时关闭列内约束，避免重复生成主键或唯一约束，结束时恢复字段原值。
     *
     * @param ddlTableInfo 包含字段、表名、模式和专有属性的表模型
     * @return 用于填充建表模板的参数
     */
    public Map<String, String> getTemplateParams(DDLTableInfo ddlTableInfo) {
        Map<@Nullable String, @Nullable String> res = Maps.newHashMap();
        List<DDLIndexInfo> ddlIndexInfoList = ddlTableInfo.getDdlIndexInfoList();
        List<DDLFieldInfo> fieldInfoList = ddlTableInfo.getFieldInfoList();
        CheckUtils.notNull(fieldInfoList, "fieldInfoList");
        String dbType = this.opContext.getDbType();
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext);
        List<String> ddlFieldInfoList = ListTs.newList();
        for (DDLFieldInfo ddlFieldInfo : fieldInfoList) {
            /*
             * 本次建表由表级渲染器统一生成约束，避免同一约束同时出现在列定义中。
             */
            boolean generateConstraints = ddlFieldInfo.isGenConstraint();
            try {
                ddlFieldInfo.setGenConstraint(false);
                ddlFieldInfoList.add(SP.SPACE + opColumnConstraints.getCreateColumnSql(ddlFieldInfo));
            } finally {
                ddlFieldInfo.setGenConstraint(generateConstraints);
            }
        }
        OpTableConstraints opTableConstraints = OpSelector.selectOpCT(opContext);
        List<String> tableConstraints = opTableConstraints.getTableConstraints();
        if (CollUtil.isNotEmpty(tableConstraints)) {
            ddlFieldInfoList.addAll(ListTs.map(tableConstraints, e -> SP.SPACE + e));
        }
        String join = ListTs.join(",\n", ddlFieldInfoList);
        res.put(CREATE_DEFINITION, join);
        String schema = ddlTableInfo.getSchema();
        String tableName1 = ddlTableInfo.getTableName();
        OpContext opContext1 = this.getOpContext();
        OpConfig opConfig = opContext1.getOpConfig();
        res.put(TABLE_NAME, opConfig.qualifiedTableName(schema, tableName1, opContext1.getConnection(), ddlTableInfo.isEscapeTableName()));
        /*
         * 仅在匹配此通用语法的方言中输出临时表修饰符。
         */
        if (ddlTableInfo.isTemporary() && !ListTs.asList(DbType.SQL_SERVER.getDb()).contains(dbType))
            res.put(TEMPORARY, "temporary");
        /*
         * 仅为使用此通用语法的方言输出存在性判断。
         */
        if (ddlTableInfo.isIfNotExists() && !ListTs.asList(DbType.ORACLE.getDb(), DbType.SQL_SERVER.getDb(), DbType.DB2.getDb()).contains(dbType))
            res.put(IF_NOT_EXIST, "if not exists");
        /*
         * 仅为 PostgreSQL 生成不写入日志的表选项。
         */
        if (ddlTableInfo.isPgUnlogged() && DbType.POSTGRE_SQL.getDb().equals(dbType))
            res.put(UN_LOGGED, "unlogged");
        List<String> tableAttrs = opTableConstraints.getTableOptions();

        if (CollUtil.isNotEmpty(tableAttrs))
            res.put(TABLE_OPTIONS, ListTs.join(SP.NEWLINE, tableAttrs));
        List<String> partitionOptions = opTableConstraints.getPartitionOptions();
        if (CollUtil.isNotEmpty(partitionOptions))
            res.put(PARTITION_OPTIONS, ListTs.join(SP.NEWLINE, partitionOptions));
        return res;
    }

    /**
     * 使用当前上下文和方言模板生成建表语句。
     *
     * @return 完整的建表 SQL
     * @author bokun.li
     */
    @Override
    public String getCreateTableDDL() {
        DDLTableInfo ddlTableInfo = opContext.getDdlTableInfo();
        CheckUtils.notNull(ddlTableInfo, "ddlTableInfo");
        OpConfig opConfig = this.getOpContext().getOpConfig();
        return StrUtil.addSuffixIfNot(opConfig.patchStrWithTemplate(ddlTableInfo, getTemplate(), FIELD_MAP, extParamMap, this::getTemplateParams), SP.SEMICOLON);
    }

    /**
     * 取得表注释原文。模型未配置时，根据实体注解或实体类简称推导。
     *
     * @return 可用于注释比较或 SQL 生成的原始文本
     * @author bokun.li
     */
    public String getTableComments() {
        DDLTableInfo ddlTableInfo = this.opContext.getDdlTableInfo();
        CheckUtils.notNull(ddlTableInfo,"ddlTableInfo");
        String tableComments = ddlTableInfo.getComment();
        Class<?> domainClass = ddlTableInfo.getDomainClass();
        if (null != domainClass && StrUtil.isBlank(tableComments)) {
            if (StrUtil.isBlank(tableComments) && domainClass.isAnnotationPresent(Schema.class)) {
                tableComments = domainClass.getAnnotation(Schema.class).description();
            }
            if (StrUtil.isBlank(tableComments) && domainClass.isAnnotationPresent(Desc.class)) {
                tableComments = domainClass.getAnnotation(Desc.class).value();
            }
            if (StrUtil.isBlank(tableComments)) {
                tableComments = domainClass.getSimpleName();
            }
        }
        return tableComments;
    }

    /**
     * 收集当前方言可在建表后单独执行的表、列注释。
     * 部分方言将注释放入建表语句，或由方言子类采用特定语法生成。
     *
     * @return 独立注释 SQL 列表，通用实现无法生成的方言可返回 {@code null}
     */
    @Override
    public List<String> getCreateTableComments() {
        String dbType = this.opContext.getDbType();
        if (ListTs.asList(DbType.MYSQL.getDb(), DbType.SQL_SERVER.getDb()).contains(dbType)) return null;
        List<String> comments = ListTs.newList();
        DDLTableInfo ddlTableInfo = this.opContext.getDdlTableInfo();
        List<DDLFieldInfo> fieldInfoList = ddlTableInfo.getFieldInfoList();
        String tableComment = getTableComment();
        if (StrUtil.isNotBlank(tableComment)) {
            comments.add(tableComment);
        }
        if (CollUtil.isNotEmpty(fieldInfoList)) {
            for (DDLFieldInfo fieldInfo : fieldInfoList) {
                String fieldComment = getFieldComment(fieldInfo);
                if (StrUtil.isNotBlank(fieldComment)) {
                    comments.add(fieldComment);
                }
            }
        }
        return comments;
    }

    /**
     * 在支持独立表注释的方言中，生成包含限定表名和转义文字的注释语句。
     *
     * @return 表注释 SQL，缺少注释或该方言采用内联注释时为空字符串
     */
    @Override
    public String getTableComment() {
        String comment = getTableComments();
        if (StrUtil.isBlank(comment) || DbType.MYSQL.getDb().equals(opContext.getDbType())) return "";
        DDLTableInfo table = opContext.getDdlTableInfo();
        OpConfig config = opContext.getOpConfig();
        return "COMMENT ON TABLE " + config.qualifiedTableName(table.getSchema(), table.getTableName(),
                opContext.getConnection(), table.isEscapeTableName()) + " IS " + config.wrapSingleQuote(comment);
    }

    /**
     * 读取字段注释，字段未配置时检查 Java 类型上的描述注解。
     *
     * @param ddlFieldInfo 提供字段注释及类型的定义
     * @return 字段注释原文
     */
    public String getFieldComments(DDLFieldInfo ddlFieldInfo){
        String comment = ddlFieldInfo.getComment();
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        if (null != fieldClass) {
            if (StrUtil.isBlank(comment) && fieldClass.isAnnotationPresent(Desc.class)) {
                comment = fieldClass.getAnnotation(Desc.class).value();
            }
            if (StrUtil.isBlank(comment) && fieldClass.isAnnotationPresent(Schema.class)) {
                comment = fieldClass.getAnnotation(Schema.class).description();
            }
        }
        return comment;
    }
    /**
     * 渲染单条独立列注释。模式和表名优先取字段配置，缺失时采用当前上下文。
     *
     * @param ddlFieldInfo 包含列名、所属表和注释的字段定义
     * @return 独立列注释 SQL，缺少注释或当前方言采用其他方式时为空
     */
    @Override
    public String getFieldComment(DDLFieldInfo ddlFieldInfo) {
        String schema = ddlFieldInfo.getSchema();
        String tableName = ddlFieldInfo.getTableName();
        tableName = StrUtil.isBlankIfStr(tableName)?this.getOpContext().getTableName():tableName;
        schema = StrUtil.isBlankIfStr(schema)?this.getOpContext().getSchema():schema;
        String dbType = this.opContext.getDbType();
        if (ListTs.asList(DbType.MYSQL.getDb(), DbType.SQL_SERVER.getDb()).contains(dbType)) return null;
        OpConfig opConfig = this.opContext.getOpConfig();
        DDLTableInfo table = opContext.getDdlTableInfo();
        String comment = getFieldComments(ddlFieldInfo);
        if (StrUtil.isNotBlank(comment)) {
            return String.format("COMMENT ON COLUMN %s IS %s",
                    opConfig.qualifiedTableName(schema, tableName, this.opContext.getConnection(),
                            table != null && table.isEscapeTableName())
                            + SP.DOT
                            + opConfig.getColumnNameAndEscape(ddlFieldInfo.getName(), this.opContext.getConnection(), false)
                    , opConfig.wrapSingleQuote(comment));
        }
        return "";
    }

    /**
     * 按表模型中的顺序生成索引 SQL，过滤空语句及重复语句。
     *
     * @return 建表后可执行的索引语句列表
     */
    @Override
    public List<String> getIndexList() {
        OpDdlIndex opSqlCommands = OpSelector.selectOpIndex(this.getOpContext());
        List<DDLIndexInfo> ddlIndexInfos = Optional.ofNullable(this.getOpContext())
                .map(OpContext::getDdlTableInfo)
                .map(DDLTableInfo::getDdlIndexInfoList)
                .orElse(ListTs.newList());
        List<String> objects = ListTs.newList();
        if (CollUtil.isNotEmpty(ddlIndexInfos)) {
            for (DDLIndexInfo ddlIndexInfo : ddlIndexInfos) {
                String indexes = opSqlCommands.getIndexes(ddlIndexInfo);
                if (StrUtil.isNotBlank(indexes) && !objects.contains(indexes)) {
                    objects.add(indexes);
                }
            }
        }
        return objects;
    }
}
