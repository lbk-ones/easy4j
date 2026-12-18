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
package io.github.lbkones.dbaccess.dll.op.impl.mp;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.api.MetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.impl.idx.AbstractOpDdlIndex;

import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.vendor.Vendor;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import org.springframework.core.annotation.AnnotationUtils;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;

import java.lang.reflect.Field;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 扫描实体类、字段和相关映射注解，生成用于建表或结构预览的期望模型。
 *
 * @author bokun.li
 */
@Getter
public class JavaClassMetaInfoParse implements MetaInfoParse {

    OpContext opContext;

    /**
     * 创建尚未设定上下文的实体解析器。
     */
    public JavaClassMetaInfoParse() {
    }

    /**
     * 使用已建立的上下文创建实体解析器。
     *
     * @param opContext 包含实体类、数据库方言和目标模式的操作上下文
     */
    public JavaClassMetaInfoParse(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 指定解析实体和查询目标表时使用的上下文。
     *
     * @param opContext 提供实体类型及目标连接信息的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 读取实体的表、列、主键和索引声明，并同步当前数据库元数据。
     *
     * @return 实体类对应的期望表结构
     */
    @Override
    public DDLTableInfo parse() {
        return getDdlTableInfo();
    }

    /**
     * 将表注解声明的索引转换为可供方言处理的索引模型，保留原注解。
     *
     * @param domainClass 可能包含索引声明的实体类
     * @return 从表注解提取的索引定义列表
     * @author bokun.li
     */
    private List<DDLIndexInfo> getIndexInfoList(Class<?> domainClass) {
        List<DDLIndexInfo> objects = ListTs.newList();
        if (domainClass.isAnnotationPresent(DDLTable.class)) {
            DDLTable annotation = domainClass.getAnnotation(DDLTable.class);
            DDLIndex[] indexes = annotation.indexes();
            for (DDLIndex index : indexes) {
                Map<String, Object> annotationAttributes = AnnotationUtils.getAnnotationAttributes(index);
                DDLIndexInfo ddlIndexInfo = BeanUtil.mapToBean(annotationAttributes, DDLIndexInfo.class, new CopyOptions(false, true, Set.of(), false, true));
                ddlIndexInfo.setDdlIndex(index);
                objects.add(ddlIndexInfo);
            }
        }
        return objects;
    }


    /**
     * 组装实体表模型，解析索引归属及字段定义，并按有效表名查询实际结构。
     *
     * @return 包含字段和索引声明的期望表模型
     */
    private DDLTableInfo getDdlTableInfo() {
        CheckUtils.checkByLambda(this.opContext, OpContext::getDomainClass);
        Class<?> aclass = this.opContext.getDomainClass();
        DDLTableInfo ddlTableInfo = new DDLTableInfo();
        DDLTable annotation = aclass.getAnnotation(DDLTable.class);
        if (null != annotation) {
            Map<String, Object> annotationAttributes = AnnotationUtils.getAnnotationAttributes(annotation);
            ddlTableInfo = BeanUtil.mapToBean(annotationAttributes, DDLTableInfo.class, new CopyOptions(false, true, Set.of(), false, true));
        }
        ddlTableInfo.setTableName(getTableName(aclass,this.opContext.getDialect()));
        ddlTableInfo.setDomainClass(aclass);

        ddlTableInfo.setDbVersion(this.opContext.getDbVersion());
        ddlTableInfo.setSchema(this.opContext.getSchema());
        ddlTableInfo.setDbType(this.opContext.getDbType());
        List<DDLIndexInfo> ddlIndexInfos = getIndexInfoList(aclass);
        Map<String, DDLIndexInfo> columnVsIndexMap = MapUtil.newHashMap();

        /*
         * 先整理索引归属，再解析字段，使两处使用相同的索引名和列名规则。
         */
        handlerIndexInfo(ddlIndexInfos, ddlTableInfo, columnVsIndexMap);

        List<DDLFieldInfo> ddlFieldInfos = getDdlFieldInfoList(ddlTableInfo, aclass, columnVsIndexMap);
        ddlTableInfo.setFieldInfoList(ddlFieldInfos);
        addFieldIndexes(ddlTableInfo, ddlIndexInfos);
        ddlTableInfo.setDdlIndexInfoList(ddlIndexInfos);

        DdlMetadata.updateContext(opContext, DdlMetadata.read(opContext, ddlTableInfo.getTableName(), false));
        return ddlTableInfo;
    }

    /**
     * 为标记 isIndex 的字段生成单列索引，复用表上已有的同名单列键定义。
     * 在解析联合约束归属之后补充索引，保留显式联合索引及其键顺序。
     *
     * @param table 已解析字段和有效模式的实体表模型
     * @param indexes 可追加隐式索引的表级索引列表
     */
    private void addFieldIndexes(DDLTableInfo table, List<DDLIndexInfo> indexes) {
        Set<String> singleColumns = new HashSet<>();
        for (DDLIndexInfo index : indexes) {
            if (index.getKeys() != null && index.getKeys().length == 1) {
                singleColumns.add(DdlMetadata.columnName(opContext, index.getKeys()[0]));
            }
        }
        for (DDLFieldInfo field : table.getFieldInfoList()) {
            if (field.isIndex() && singleColumns.add(DdlMetadata.columnName(opContext, field.getName()))) {
                indexes.add(new DDLIndexInfo()
                        .setTableName(table.getTableName())
                        .setSchema(table.getSchema())
                        .setKeys(new String[]{field.getName()})
                        .setType(IndexType.BTREE));
            }
        }
    }

    /**
     * 补齐索引的模式和表名，确定稳定的索引名，并将转换后的字段名关联到索引定义。
     *
     * @param ddlIndexInfos 从实体提取的索引定义列表
     * @param ddlTableInfo 提供有效表名和目标模式的表模型
     * @param columnVsIndexMap 用于保存索引字段与索引定义关系的映射
     */
    private void handlerIndexInfo(List<DDLIndexInfo> ddlIndexInfos, DDLTableInfo ddlTableInfo, Map<String, DDLIndexInfo> columnVsIndexMap) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        for (DDLIndexInfo ddlIndexInfo : ddlIndexInfos) {
            ddlIndexInfo.setTableName(ddlTableInfo.getTableName());
            ddlIndexInfo.setSchema(ddlTableInfo.getSchema());
            ddlIndexInfo.setName(AbstractOpDdlIndex.indexName(ddlIndexInfo, opConfig));
            String[] keys = ddlIndexInfo.getKeys();
            if (ListTs.isNotEmpty(keys)) {
                for (String key : keys) {
                    columnVsIndexMap.put(opConfig.getColumnName(key), ddlIndexInfo);
                }
            }
        }
    }
    /**
     * 通过实体映射规则获得表名，并按当前命名配置和方言生成 SQL 标识符。
     *
     * @param clazz 需要解析表名的实体类型
     * @param dialect 提供标识符转义规则的数据库方言
     * @return 实体对应的表名标识符，实体类型为空时返回 {@code null}
     */
    public String getTableName(Class<?> clazz, Dialect dialect) {
        OpConfig opConfig = this.opContext.getOpConfig();
        if (clazz == null) return null;
        StringBuilder sb = new StringBuilder();
        String tableName = Vendor.getTableName(clazz, false);
        String underlineCase = dialect.escape(opConfig.autoCase(tableName, true));
        sb.append(underlineCase);
        return sb.toString();
    }

    /**
     * 实例化实体以读取初始值，遍历参与持久化映射的字段并生成字段模型。
     * 显式声明的数字默认值优先于实例字段的初始值。
     *
     * @param ddlTableInfo 提供字段归属和数据库版本的表模型
     * @param aclass 需要提取字段的实体类
     * @param columnVsIndexMap 按已规范化列名组织的索引定义
     * @return 按解析顺序排列的字段模型列表
     */
    private List<DDLFieldInfo> getDdlFieldInfoList(DDLTableInfo ddlTableInfo, Class<?> aclass, Map<String, DDLIndexInfo> columnVsIndexMap) {
        Object newInstance = ReflectUtil.newInstance(aclass);
        List<DDLFieldInfo> objects = ListTs.newLinkedList();
        Field[] fields = ReflectUtil.getFields(aclass);
        for (Field field : fields) {
            if (! Vendor.skipColumn(field)) {
                DDLField annotation = field.getAnnotation(DDLField.class);
                if (null != annotation) {
                    Map<String, Object> annotationAttributes = AnnotationUtils.getAnnotationAttributes(annotation);
                    DDLFieldInfo ddlFieldInfo1 = BeanUtil.mapToBean(annotationAttributes, DDLFieldInfo.class, new CopyOptions(false, true, Set.of(), false, true));
                    ddlFieldInfo1.setDefNum(annotation.defInt());
                    fieldMetaInfoExtraParse(ddlTableInfo, newInstance, field, ddlFieldInfo1, columnVsIndexMap);
                    objects.add(ddlFieldInfo1);
                } else {
                    DDLFieldInfo ddlFieldInfo = new DDLFieldInfo();
                    fieldMetaInfoExtraParse(ddlTableInfo, newInstance, field, ddlFieldInfo, columnVsIndexMap);
                    objects.add(ddlFieldInfo);
                }
            }
        }
        return objects;
    }

    /**
     * 补齐字段的 Java 类型、名称、默认值、注释和索引对应关系，并兼容其他持久化框架的注解。
     * 主键字段的联合主键顺序由实体字段顺序确定。
     *
     * @param ddlTableInfo 字段所属的表模型
     * @param newInstance 用于读取字段初始值的实体实例
     * @param field 需要解析的反射字段
     * @param ddlFieldInfo 待填充的字段模型
     * @param columnVsIndexMap 按规范化列名索引的索引定义映射
     * @author bokun.li
     */
    public void fieldMetaInfoExtraParse(DDLTableInfo ddlTableInfo, Object newInstance, Field field, DDLFieldInfo ddlFieldInfo, Map<String, DDLIndexInfo> columnVsIndexMap) {
        Class<?> type = Wd.type(field.getType());
        ddlFieldInfo.setFieldClass(type);
        /*
         * 字段未使用 DDL 注解指定注释时，从描述注解补齐。
         */
        String comment = ddlFieldInfo.getComment();
        if (StrUtil.isBlank(comment) && field.isAnnotationPresent(Desc.class))
            comment = field.getAnnotation(Desc.class).value();
        if (StrUtil.isBlank(comment) && field.isAnnotationPresent(Schema.class))
            comment = field.getAnnotation(Schema.class).description();
        ddlFieldInfo.setComment(comment);

        /*
         * 读取 MyBatis-Plus 映射注解中的字段和主键信息。
         */
        {
            if (StrUtil.isBlank(ddlFieldInfo.getName()) && field.isAnnotationPresent(TableField.class))
                ddlFieldInfo.setName(field.getAnnotation(TableField.class).value());
            /*
             * 从主键注解推导是否启用数据库自增。
             */
            if (!ddlFieldInfo.isAutoIncrement()) {
                if (field.isAnnotationPresent(TableId.class)) {
                    TableId annotation = field.getAnnotation(TableId.class);
                    if (annotation.type() == IdType.AUTO) {
                        ddlFieldInfo.setAutoIncrement(true);
                    }
                }
            }
            if (!ddlFieldInfo.isPrimary() && field.isAnnotationPresent(TableId.class)) {
                ddlFieldInfo.setPrimary(true);
            }
        }

        /*
         * 读取 JDBC 字段注解，为当前字段补齐名称和主键属性。
         */
        {
            if (field.isAnnotationPresent(JdbcColumn.class)) {
                JdbcColumn annotation = field.getAnnotation(JdbcColumn.class);
                if (!ddlFieldInfo.isAutoIncrement() && annotation.autoIncrement()) ddlFieldInfo.setAutoIncrement(true);

                if (StrUtil.isBlank(ddlFieldInfo.getName()))
                    ddlFieldInfo.setName(field.getAnnotation(JdbcColumn.class).name());

                if (!ddlFieldInfo.isPrimary() && annotation.isPrimaryKey()) ddlFieldInfo.setPrimary(true);

                if (annotation.toJson()) ddlFieldInfo.setJson(true);

                String s = annotation.pgType();
                if (StrUtil.isNotBlank(s)) ddlFieldInfo.setDataType(s);
            }
        }

        /*
         * 读取 JPA 列、主键及生成策略注解。
         */
        {
            if (field.isAnnotationPresent(Column.class)) {
                Column annotation = field.getAnnotation(Column.class);
                if (StrUtil.isBlank(ddlFieldInfo.getName()))
                    ddlFieldInfo.setName(field.getAnnotation(Column.class).name());
                int length = annotation.length();
                ddlFieldInfo.setDataLength(length);
                int precision = annotation.precision();
                int scale = annotation.scale();
                if (precision > 0 && ddlFieldInfo.getDataLength() == 0) {
                    ddlFieldInfo.setDataLength(precision);
                }
                if (scale > 0 && ddlFieldInfo.getDataDecimal() == 0) {
                    ddlFieldInfo.setDataDecimal(scale);
                }
                if (!annotation.nullable()) {
                    ddlFieldInfo.setNotNull(true);
                }
                if (annotation.unique()) {
                    ddlFieldInfo.setUnique(true);
                }
                String s = annotation.columnDefinition();
                if (StrUtil.isNotBlank(s)) {
                    if (s.contains(SP.LEFT_BRACKET) && s.contains(SP.RIGHT_BRACKET)) {
                        try {
                            String dataType = s.substring(0, s.indexOf(SP.LEFT_BRACKET));
                            ddlFieldInfo.setDataType(dataType);
                            String dataLengthAndScale = s.substring(s.indexOf(SP.LEFT_BRACKET));
                            String s1 = StrUtil.unWrap(dataLengthAndScale, SP.LEFT_BRACKET, SP.RIGHT_BRACKET);
                            String[] split = s1.split(SP.COMMA);
                            for (int i = 0; i < split.length; i++) {
                                String s2 = split[i];
                                String trim = StrUtil.trim(s2);
                                if (i == 0 && ddlFieldInfo.getDataLength() == 0)
                                    ddlFieldInfo.setDataLength(Integer.parseInt(trim));
                                if (i == 1 && ddlFieldInfo.getDataDecimal() == 0)
                                    ddlFieldInfo.setDataDecimal(Integer.parseInt(trim));
                            }
                        } catch (Exception ignored) {
                        }
                    } else {
                        ddlFieldInfo.setDataType(s);
                    }
                }
            }

            /*
             * 将大文本注解映射为大对象字段属性。
             */
            if (!ddlFieldInfo.isLob() && field.isAnnotationPresent(Lob.class)) {
                ddlFieldInfo.setLob(true);
            }

            if (!ddlFieldInfo.isPrimary() && field.isAnnotationPresent(Id.class)) {
                ddlFieldInfo.setPrimary(true);
            }
        }

        /*
         * 仅在注解未提供相关默认值时从实例初始值补齐文本或数字默认值。
         */
        Object fieldValue = ReflectUtil.getFieldValue(newInstance, field);
        if (null != fieldValue) {
            if (fieldValue instanceof CharSequence && StrUtil.isBlank(ddlFieldInfo.getDef())) {
                ddlFieldInfo.setDef(fieldValue.toString());
            }
            if ((type == int.class || type == Integer.class) && ddlFieldInfo.getDefNum() == -1) {
                int fieldValue1 = (int) fieldValue;
                ddlFieldInfo.setDefNum(fieldValue1);
            }
            if (fieldValue instanceof Date) {
                ddlFieldInfo.setDefTime(true);
            }
        }
        if (StrUtil.isBlank(ddlFieldInfo.getName())) {
            ddlFieldInfo.setName(field.getName());
        }
        /*
         * 保留原生 PostgreSQL 历史命名。兼容产品交给 OpConfig 先转下划线再小写，
         * 避免提前把 itemName 变成 itemname，导致 ORM 访问的 item_name 不存在。
         */
        OpConfig opConfig = this.opContext.getOpConfig();
        if (opConfig.isPgAutoLowerCase() && Objects.equals(this.opContext.getDbType(), DbType.POSTGRE_SQL.getDb())) {
            ddlFieldInfo.setName(ddlFieldInfo.getName().toLowerCase());
        }
        if (opConfig.isOracleAutoUpperCase() && Objects.equals(this.opContext.getDbType(), DbType.ORACLE.getDb())) {
            ddlFieldInfo.setName(ddlFieldInfo.getName().toUpperCase());
        }
        if (opConfig.isH2AutoUpperCase() && Objects.equals(this.opContext.getDbType(), DbType.H2.getDb())) {
            ddlFieldInfo.setName(ddlFieldInfo.getName().toUpperCase());
        }
        if (opConfig.isDb2AutoUpperCase() && Objects.equals(this.opContext.getDbType(), DbType.DB2.getDb())) {
            ddlFieldInfo.setName(ddlFieldInfo.getName().toUpperCase());
        }
        /*
         * 使用同一命名规则定位关联索引及键内序号。
         */
        String name = ddlFieldInfo.getName();
        DDLIndexInfo ddlIndexInfo = columnVsIndexMap.get(opConfig.getColumnName(name));
        if (null != ddlIndexInfo) {
            ddlFieldInfo.setIndexName(ddlIndexInfo.getName());
            String[] keys = ddlIndexInfo.getKeys();
            int i = ListTs.mapToList(ListTs.asList(keys), opConfig::getColumnName).indexOf(opConfig.getColumnName(name));
            ddlFieldInfo.setIndexSort(i == -1 ? 0 : (short) i);
        } else {
            ddlFieldInfo.setIndexName("none");
            ddlFieldInfo.setIndexSort((short) 0);
        }
        /*
         * 表级主键约束隐含非空要求。归零键内序号可保留实体中主键字段的顺序。
         */
        if (ddlFieldInfo.isPrimary()) {
            ddlFieldInfo.setNotNull(false);
            ddlFieldInfo.setIndexSort((short) 0);
        }
        /*
         * 使用已解析的模式、表名和版本补齐字段所属位置。
         */
        ddlFieldInfo.setTableName(ddlTableInfo.getTableName());
        ddlFieldInfo.setSchema(ddlTableInfo.getSchema());

        ddlFieldInfo.setDbVersion(ddlTableInfo.getDbVersion());
    }
}
