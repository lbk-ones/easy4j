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
package io.github.lbkones.dbaccess.dll.op.impl.idx;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlIndex;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * 提供建索引 SQL 的公共模板、名称生成和字段转义逻辑。
 */
@Getter
public abstract class AbstractOpDdlIndex implements OpDdlIndex {

    OpContext opContext;


    public static final String INDEX_TYPE_NAME = "INDEX_TYPE_NAME";
    public static final String INDEX_NAME = "INDEX_NAME";
    public static final String TABLE_NAME = "TABLE_NAME";
    public static final String USING = "USING";
    public static final String COLUMNS = "COLUMNS";

    /*
     * 内置可选占位符只在类初始化时登记，运行期间不再改写。
     */
    private static final Map<String, String> FIELD_MAP = MapUtil.newHashMap();
    /*
     * 保存方言额外提供的模板值，同名值优先于从模型提取的值。
     */
    private final Map<String, String> extParamMap = MapUtil.newHashMap();

    static {
        FIELD_MAP.put(INDEX_TYPE_NAME, INDEX_TYPE_NAME);
        FIELD_MAP.put(INDEX_NAME, INDEX_NAME);
        FIELD_MAP.put(TABLE_NAME, TABLE_NAME);
        FIELD_MAP.put(USING, USING);
        FIELD_MAP.put(COLUMNS, COLUMNS);
    }

    /**
     * 绑定用来选择索引语法和转义标识符的上下文。
     *
     * @param opContext 包含数据库方言、连接和表模型的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 根据当前方言决定索引方法子句在建索引语句中的位置。
     *
     * @return 带索引类型、名称、表名和索引键占位符的 SQL 模板
     */
    public String getTemplate(){
        if (DbType.MYSQL.getDb().equals(opContext.getBaseDbType())) {
            return "create [INDEX_TYPE_NAME] index [INDEX_NAME] [USING] ON [TABLE_NAME] ([COLUMNS])";
        }
        return "create [INDEX_TYPE_NAME] index [INDEX_NAME] ON [TABLE_NAME] [USING] ([COLUMNS])";
    }

    /**
     * 登记方言扩展占位符及其值。
     *
     * @param field 模板中的扩展占位符名称
     * @param value 将填入占位符的 SQL 片段
     * @author bokun.li
     */
    public void put(String field, String value) {
        /*
         * 扩展值仅对当前方言实例生效，禁止改写其他实例共享的模板字段。
         */
        extParamMap.putIfAbsent(field, value);
    }

    /**
     * 生成索引类型、索引名、限定表名、索引方法和有序键列表等模板参数。
     *
     * @param ddlIndexInfo 要转换为索引语句的模型定义
     * @return 索引 SQL 模板参数
     */
    public Map<String, String> getTemplateParams(DDLIndexInfo ddlIndexInfo) {
        Map<@Nullable String, @Nullable String> res = MapUtil.newHashMap();
        OpConfig opConfig = this.getOpContext().getOpConfig();
        String[] keys = ddlIndexInfo.getKeys();
        CheckUtils.checkTrue(keys == null || keys.length == 0, "keys not allow be empty");
        String indexTypeName = indexTypeName(ddlIndexInfo);
        if (StrUtil.isNotBlank(indexTypeName)) {
            res.put(INDEX_TYPE_NAME,indexTypeName);
        }

        res.put(INDEX_NAME, opConfig.escapeCn(indexName(ddlIndexInfo, opConfig), opContext.getConnection(), false));

        res.put(TABLE_NAME, opConfig.qualifiedTableName(ddlIndexInfo.getSchema(), ddlIndexInfo.getTableName(),
                opContext.getConnection(), opContext.getDdlTableInfo() != null && opContext.getDdlTableInfo().isEscapeTableName()));


        String using = ddlIndexInfo.getUsing();
        if (StrUtil.isNotBlank(using)) {
            res.put(USING,"using " + using);
        }

        String nameA = ListTs.asList(keys)
                .stream()
                .map(e-> opConfig.getColumnNameAndEscape(e,this.opContext.getConnection(), false))
                .collect(Collectors.joining(","));
        res.put(COLUMNS,nameA);
        return res;
    }

    /**
     * 优先读取显式类型名称，否则根据索引枚举识别唯一索引。
     *
     * @param index 提供显式类型或枚举类型的索引定义
     * @return 可填入 SQL 的类型文本，普通索引返回空字符串
     */
    public static String indexTypeName(DDLIndexInfo index) {
        if (StrUtil.isNotBlank(index.getIndexTypeName())) return index.getIndexTypeName();
        return index.getType() != null && "UNIQUE".equalsIgnoreCase(index.getType().getIndexName()) ? "UNIQUE" : "";
    }

    /**
     * 保留显式索引名。对于自动生成的名称，根据表名及键顺序构造稳定名称，并限制长度。
     *
     * @param index 提供显式名称或命名依据的索引定义
     * @param config 提供默认命名和名称长度处理的操作配置
     * @return 用于 SQL 渲染和结构比对的有效索引名
     */
    public static String indexName(DDLIndexInfo index, OpConfig config) {
        if (StrUtil.isNotBlank(index.getName())) return index.getName();
        return config.get63UnderLineName(config.compatibleGetIdxName(index, index.getKeys(),
                indexTypeName(index), config, index.getName()));
    }




    /**
     * 校验索引定义并按方言模板渲染单条建索引语句。
     *
     * @param ddlFieldInfo 包含表名、索引类型、名称和索引键的定义
     * @return 建索引 SQL
     */
    @Override
    public String getIndexes(DDLIndexInfo ddlFieldInfo) {
        CheckUtils.notNull(ddlFieldInfo,"ddlFieldInfo");
        CheckUtils.checkByLambda(ddlFieldInfo,DDLIndexInfo::getTableName);
        OpConfig opConfig = this.getOpContext().getOpConfig();
        return opConfig.patchStrWithTemplate(ddlFieldInfo, getTemplate(), FIELD_MAP, extParamMap, this::getTemplateParams);
    }
}
