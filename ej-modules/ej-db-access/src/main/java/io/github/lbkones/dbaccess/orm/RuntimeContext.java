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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.orm.plugin.IPlugin;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.orm.runner.LogResult;
import io.github.lbkones.dbaccess.orm.runner.PsRes;
import lombok.Data;
import lombok.experimental.Accessors;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;

/**
 * 这是运行时包装类
 *
 * @param <T>
 */
@Data
@Accessors(chain = true)
public class RuntimeContext<T> {

    // 传进来的对象集合，如果是单个则数量为1
    private List<T> params;
    @lombok.Getter(lombok.AccessLevel.NONE)
    @lombok.Setter(lombok.AccessLevel.NONE)
    ContextHolder.Route previousRoute;
    private DataSource connectionSource;
    private List<IPlugin> plugins;
    private Integer queryTimeoutSeconds;
    private WhereBuild restrictions;
    private IWhereBuild predicateRoot;
    private boolean userPredicate;

    /**
     * 单条查询和存在性检查仅需首行。仅作用于当前语句，不改变共享配置或 SQL 文本。
     */
    private boolean firstOnly;

    /**
     * 当前查询的最外层是否包含分组或聚合过滤，用于决定统计时是否需要派生表。
     */
    private boolean grouped;

    /**
     * 原生查询返回基础类型时直接读取首列，不创建实体映射器。
     */
    private boolean scalarResult;


    // 连接对象
    private Connection connection;

    // 数据库方言
    private Dialect dialect;

    // 操作类型
    private OperateType operateType;

    // 最后的sql
    private String sql;

    // where后面的sql
    private String whereSql;

    // where后面sql的参数值
    private List<Object> whereArgs;


    // 更新有可能传入值 updateArgs：value1、value2
    // update tablex set name1='value1',name2='value2'
    private List<Object> updateArgs;

    // 表名
    private String tableName;

    // schema名称
    private String schema;


    // 更新跳过null值
    private boolean isSkipNull;

    // 查Map结果是否转为驼峰
    private boolean resultFieldToCamel;

    // 对象类型
    private Class<T> clazz;

    // 查询的字段
    private List<String> selectFields;

    // 更新时候的 sqlSet 如果这个有值、说明这个字段updateFields没值
    private List<String> sqlSet;

    // 转义的查询字段
    private List<String> escapeSelectFields;


    // 工具类
    private AccessUtils accessUtils;

    // 所有字段信息
    private List<AccessField> columnInfoList;

    // 主键值
    private List<AccessField> idList;

    // 递增列集合
    private List<AccessField> autoIncrementList;

    // 暂时跳过打印sql
    private boolean tempSkipPrintSql;

    // 打印sql的时候的临时传参，该参数优先于io.github.lbkones.dbaccess.orm.RuntimeContext.getArgs
    private List<Object> tempPrintSqlArgs;

    private Integer tempEffectRows;

    // 要更新的字段 以group字段来区分条数
    private List<AccessField> updateFields;

    // 要写入的字段列表 以group字段来区分条数
    private List<AccessField> insertFields;

    // 是否跳过sql解析
    private boolean skipParseSql;

    // 自定义ps操作
    private Function<RuntimeContext<?>, PsRes> psOperateFunction;

    // 数据库类型
    private String dbType;

    // 请求传参
    private Access<T> access;

    // join查询构造器
    private SqlWrapper sqlWrapper;

    // 参数名称前缀
    private String argNamePrefix;

    // 最后追加的sql
    private String lastSql = "";

    // 分页传参
    private Page<T> page;

    // 是否返回map
    private boolean returnMap;

    private boolean skipTail = false;

    // 执行结果
    private LogResult logResult;

    // 额外参数
    private Map<String, Object> extParams = new HashMap<>();

    private List<EasyMap<String, Object>> resultMapList;
    private List<T> resultList;
    private int effectRows;
    private long count;
    private boolean exists;

    // 批处理大小
    private int batchSize = 200;

    // 是否走batch模式
    private boolean batchIs = false;

    /**
     * 为本次语句添加不可被用户 OR 条件放宽的等值过滤，不修改调用方持有的构造器。
     *
     * @param column 已映射的数据库列名
     * @param value 通过 JDBC 绑定的参数值
     */
    public void restrict(String column, Object value) {
        if (restrictions == null) restrictions = WhereBuild.get();
        restrictions.eq(column, value);
    }

    public String getDotTableName() {
        return ListTs.join(SP.DOT, ListTs.asList(schema, tableName));
    }

    /**
     * 只提取行号最小的一组作为列模板，避免每次构造 SQL 时为所有行创建分组和有序映射。
     *
     * @param candidateList 插入或更新字段，空集合表示没有列
     * @return 独立的列副本，顺序与参数绑定一致
     */
    public List<AccessField> getColumnInfoList(List<AccessField> candidateList) {
        List<AccessField> fields = new ArrayList<>();
        int first = Integer.MAX_VALUE;
        if (candidateList != null) {
            for (var field : candidateList) {
                if (field.getGroup() < first) {
                    first = field.getGroup();
                    fields.clear();
                }
                if (field.getGroup() == first) fields.add(field.cloneNew());
            }
        }
        fields.sort(Comparator.comparing(AccessField::getColumnName));
        return fields;
    }

    /**
     * 按赋值、过滤、附加参数的顺序准备 JDBC 参数。重复读取不会修改字段列表。
     *
     * @return 本条语句使用的参数副本
     */
    public List<Object> getArgs() {
        List<Object> args = new ArrayList<>();
        if (operateType == OperateType.INSERT) {
            groupSortAddArgs(args, insertFields);
        } else {
            if (operateType == OperateType.UPDATE) {
                if (updateArgs != null) args.addAll(updateArgs);
                groupSortAddArgs(args, updateFields);
            }
            if (whereArgs != null) args.addAll(whereArgs);
        }
        if (access != null && access.getArgs() != null) args.addAll(access.getArgs());
        return args;
    }

    /**
     * 行号按数值排序，避免第十行排到第二行之前。对副本稳定排序，保留插件可见的原字段顺序。
     *
     * @param args 顺序追加参数的目标列表
     * @param fields 各行的待绑定字段，空时直接返回
     */
    private void groupSortAddArgs(List<Object> args, List<AccessField> fields) {
        if (fields == null || fields.isEmpty()) return;
        for (var field : orderedFields(fields)) {
            if (!field.isSkipPsSet()) args.add(field.getColumnValue());
        }
    }

    private static final Comparator<AccessField> BIND_ORDER =
            Comparator.comparingInt(AccessField::getGroup).thenComparing(AccessField::getColumnName);

    /**
     * SQL 生成和参数绑定使用同一行列序。已排序时只读取原列表，乱序时才复制并稳定排序，
     * 以免改动插件可见的行列位置。字段对象仍属于本次上下文。
     *
     * @param fields 当前写入字段，允许为空
     * @return 按行号及列名升序排列的字段，调用方不得改变列表结构
     */
    public static List<AccessField> orderedFields(List<AccessField> fields) {
        if (fields == null) return List.of();
        AccessField previous = null;
        for (var field : fields) {
            if (previous != null && BIND_ORDER.compare(previous, field) > 0) {
                var ordered = ListTs.newArrayList(fields);
                ordered.sort(BIND_ORDER);
                return ordered;
            }
            previous = field;
        }
        return fields;
    }

    public AccessConfig getConfig() {
        AccessConfig accessConfig = null;
        AccessUtils accessUtils1 = this.getAccessUtils();
        if (accessUtils1 != null) {
            accessConfig = accessUtils1.getAccessConfig();
        }
        if (accessConfig == null) {
            accessConfig = new AccessConfig();
        }
        return accessConfig;
    }

    public DataSource getDataSource(){
        return getConfig().getDataSource();
    }

    /**
     * 保存插件在本次调用内共享的附加信息。
     *
     * @param key 插件自定义的键，建议包含插件名
     * @param object 保存的值，允许为空
     */
    public void putParam(String key, Object object) {
        extParams.put(key, object);
    }

    /**
     * 读取本次调用中其他插件写入的扩展值。
     *
     * @param key 插件自定义的键
     * @return 未设置时为空
     */
    public Object param(String key) {
        return extParams.get(key);
    }

    /**
     * 保留旧版没有返回值的方法描述符，供已经编译的扩展调用。
     *
     * @param key 插件自定义的键
     * @deprecated 读取扩展值使用 {@link #param(String)}
     */
    @Deprecated
    public void getParam(String key) {
        param(key);
    }

    /**
     * 跟据数据源 生成上下文
     * @param dataSource
     * @return
     */
    public RuntimeContext<?> of(DataSource dataSource){

        AccessConfig accessConfig = new AccessConfig();
        accessConfig.setDataSource(dataSource);
        AccessUtils accessUtils1 = new AccessUtils(accessConfig);
        RuntimeContext<?> res = new RuntimeContext<>();
        res.setAccessUtils(accessUtils1);
        return res;
    }


    /**
     * 获取要写入的行数
     * @param args 参数集合
     * @return 行数
     */
    public int getInsertRows(List<Object> args) {
        List<AccessField> columnInfoList = this.getColumnInfoList(this.getInsertFields());
        int oneRowArgSize = columnInfoList.size();
        if (oneRowArgSize == 0 || args.isEmpty() || args.size() % oneRowArgSize != 0
                || (params != null && !params.isEmpty() && args.size() / oneRowArgSize != params.size())) {
            throw new AccessException("批量写入要求每行绑定相同数量的列");
        }
        return args.size() / oneRowArgSize;
    }
}
