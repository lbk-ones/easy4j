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

import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 集中处理主键和唯一键的字段顺序，使建表 SQL 和结构预览使用同一规则。
 */
public final class DdlKeys {
    /**
     * 限制该工具类被实例化。
     */
    private DdlKeys() {
    }

    /**
     * 提取主键字段，按键内序号排序。序号相同时保留字段的原始顺序。
     *
     * @param fields 表模型中按定义顺序提供的字段列表
     * @return 按主键顺序排列的列名列表
     */
    public static List<String> primary(List<DDLFieldInfo> fields) {
        return fields.stream().filter(DDLFieldInfo::isPrimary)
                .sorted(Comparator.comparingInt(DDLFieldInfo::getIndexSort)).map(DDLFieldInfo::getName).toList();
    }

    /**
     * 提取唯一键。指定相同索引名称的字段按序号组成联合唯一键，其余字段分别生成单列唯一键。
     * 对于联合唯一键，按方言过滤现有渲染规则无法支持的字段类型。
     *
     * @param fields 表模型中的字段列表
     * @param dbType 用于判断联合唯一键类型限制的数据库类型
     * @return 唯一键列表，每一项包含该键中有序排列的列名
     */
    public static List<List<String>> unique(List<DDLFieldInfo> fields, String dbType) {
        Map<String, List<DDLFieldInfo>> groups = new LinkedHashMap<>();
        List<List<String>> keys = new ArrayList<>();
        for (DDLFieldInfo field : fields) {
            if (!field.isUnique()) continue;
            String group = field.getIndexName();
            if (StrUtil.isBlank(group) || "none".equals(group)) {
                keys.add(List.of(field.getName()));
            } else {
                groups.computeIfAbsent(group, key -> new ArrayList<>()).add(field);
            }
        }
        for (List<DDLFieldInfo> group : groups.values()) {
            List<String> columns = group.stream().filter(field -> group.size() == 1 || supportsUnique(field, dbType))
                    .sorted(Comparator.comparingInt(DDLFieldInfo::getIndexSort)).map(DDLFieldInfo::getName).toList();
            if (!columns.isEmpty()) keys.add(columns);
        }
        return keys;
    }

    /**
     * 识别主键的底层索引，兼容与约束同名的索引和部分数据库约定的索引名。
     * 调用方还需核对索引的唯一性和列顺序。
     *
     * @param indexName 从数据库读取的索引名
     * @param primaryName 从数据库读取的主键约束名，驱动未提供时可以为空
     * @param dbType 读取索引的数据库类型
     * @return 索引名与主键约束名或该方言命名约定相符时返回 {@code true}
     */
    public static boolean isPrimaryIndex(String indexName, String primaryName, String dbType) {
        if (indexName.equals(primaryName)) return true;
        if (DbType.H2.getDb().equals(dbType)) return indexName.startsWith("PRIMARY_KEY_");
        /*
         * SQLite 的复合主键使用内部唯一索引，调用方还会核对索引列与主键列完全一致。
         */
        if (DbType.SQLITE.getDb().equals(dbType)) return indexName.startsWith("sqlite_autoindex_");
        return DbType.MYSQL.getDb().equals(DatabaseVariants.baseType(dbType)) && "PRIMARY".equalsIgnoreCase(indexName);
    }

    /**
     * 判断指定方言的联合唯一键渲染规则是否支持当前字段类型。
     *
     * @param field 待加入联合唯一键的字段
     * @param dbType 用于判断类型限制的数据库类型
     * @return 可以将该字段保留在联合唯一键时返回 {@code true}
     */
    private static boolean supportsUnique(DDLFieldInfo field, String dbType) {
        String type = field.getDataType();
        if (DbType.ORACLE.getDb().equals(dbType)) return !"CLOB".equalsIgnoreCase(type);
        return !DbType.H2.getDb().equals(dbType) || !("CLOB".equalsIgnoreCase(type) || "UUID".equalsIgnoreCase(type));
    }
}
