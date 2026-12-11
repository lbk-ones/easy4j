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
package easy4j.infra.dbaccess.orm;

import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.common.utils.EasyMap;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.orm.runner.LogResult;
import easy4j.infra.dbaccess.orm.runner.PsRes;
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

    // 打印sql的时候的临时传参，该参数优先于easy4j.infra.dbaccess.orm.RuntimeContext.getArgs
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

    public String getDotTableName() {
        return ListTs.join(SP.DOT, ListTs.asList(schema, tableName));
    }

    public List<AccessField> getColumnInfoList(List<AccessField> candidateList) {
        List<AccessField> objects = ListTs.newArrayList();
        Map<Integer, List<AccessField>> integerListMap = ListTs.groupBy(candidateList, AccessField::getGroup);
        TreeMap<Integer, List<AccessField>> treeMap = new TreeMap<>(integerListMap);
        Set<Map.Entry<Integer, List<AccessField>>> entries = treeMap.entrySet();
        Map.Entry<Integer, List<AccessField>> integerListEntry = ListTs.get(entries, 0);
        if (integerListEntry != null) {
            List<AccessField> value = integerListEntry.getValue();
            value.sort(Comparator.comparing(AccessField::getColumnName));
            for (AccessField accessField : value) {
                AccessField accessField1 = accessField.cloneNew();
                objects.add(accessField1);
            }
        }
        return objects;

    }

    public List<Object> getArgs() {
        List<Object> args = new LinkedList<>();
        if (OperateType.getSelectOperateTypes().contains(operateType)) {
            if (ListTs.isNotEmpty(whereArgs)) {
                args.addAll(whereArgs);
            }
        } else if (OperateType.getInsertOperateTypes().contains(operateType)) {
            if (insertFields != null) {
                insertFields = insertFields.stream().filter(e -> !e.isSkipPsSet()).toList();
            }
            groupSortAddArgs(args,insertFields);
        } else if (OperateType.getUpdateOperateTypes().contains(operateType)) {
            // UpdateBuild set 传入的参数值
            if (ListTs.isNotEmpty(updateArgs)) {
                args.addAll(updateArgs);
            }
            // 如果未使用UpdateBuild，传入的是对象集合则这个会有值
            if(ListTs.isNotEmpty(updateFields)){
                groupSortAddArgs(args,updateFields);
            }
            // where条件
            if (ListTs.isNotEmpty(whereArgs)) {
                args.addAll(whereArgs);
            }
        } else if (OperateType.getDeleteOperateTypes().contains(operateType)) {
            if (ListTs.isNotEmpty(whereArgs)) {
                args.addAll(whereArgs);
            }
        }
        Access<T> access1 = getAccess();
        if (access1 != null) {
            List<Object> args1 = access1.getArgs();
            if (ListTs.isNotEmpty(args1)) {
                args.addAll(args1);
            }
        }
        return args;
    }

    private void groupSortAddArgs(List<Object> args,List<AccessField> accessFields) {
        if(ListTs.isEmpty(accessFields)) return;
        Map<String, List<AccessField>> integerListMap = ListTs.groupBy(accessFields, e -> String.valueOf(e.getGroup()));
        TreeMap<String, List<AccessField>> treeMap = new TreeMap<>(integerListMap);
        Set<Map.Entry<String, List<AccessField>>> entries = treeMap.entrySet();
        for (Map.Entry<String, List<AccessField>> entry : entries) {
            List<AccessField> value = entry.getValue();
            value.sort(Comparator.comparing(AccessField::getColumnName));
            for (AccessField insertField : value) {
                args.add(insertField.getColumnValue());
            }
        }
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

    public void putParam(String key, Object object) {
        extParams.put(key, object);
    }

    public void getParam(String key) {
        extParams.get(key);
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
        return args.size() / oneRowArgSize;
    }
}
