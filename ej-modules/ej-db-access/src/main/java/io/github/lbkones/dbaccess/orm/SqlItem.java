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

import io.github.lbkones.pure.bean.SFunction;
import io.github.lbkones.pure.bean.LambdaUtil;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import lombok.Data;

/**
 * 保存联表查询的一张表或连接符。解析过程只读取表项，别名和投影在当前语句内生成。
 *
 * @author bokun.li
 */
@Data
public class SqlItem {

    private Class<?> clazz;

    // 拿出来on的字段
    private String on;

    // 指定这个表要查询的字段 支持别名 不传默认*
    private String[] pickArgs;

    // left join , join
    private String join;

    private IWhere whereBuild;

    private boolean joinSymbol;

    // 占位符 a,b,c 最终会解析成 a.xxx b.xxx
    private String name;

    private String tableName;

    private SqlItem() {
        this.joinSymbol = false;
    }

    // ============================================================================

    public static SqlItem leftJoin() {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setJoinSymbol(true);
        sqlItem.setJoin("left join");
        return sqlItem;
    }

    public static SqlItem rightJoin() {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setJoinSymbol(true);
        sqlItem.setJoin("right join");
        return sqlItem;
    }

    public static SqlItem join() {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setJoinSymbol(true);
        sqlItem.setJoin("join");
        return sqlItem;
    }

    public static SqlItem join(String name) {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setJoinSymbol(true);
        sqlItem.setJoin(name);
        return sqlItem;
    }

    private static <T> String getName(SFunction<T, ?> func) {
        return LambdaUtil.getFieldName(func);
    }

    /**
     * 一次分配全部投影位置，保持选择顺序，避免每追加一个字段都复制旧数组。
     *
     * @param pickArgs 字段方法引用，空数组表示由表项使用默认投影
     * @param <T> 表对应的实体类型
     * @return 顺序对应的属性名数组
     */
    @SafeVarargs
    private static <T> String[] picks(SFunction<T, ?>... pickArgs) {
        String[] pick = new String[pickArgs.length];
        for (int i = 0; i < pickArgs.length; i++) {
            pick[i] = getName(pickArgs[i]);
        }
        return pick;
    }
    // ============================================================================

    private static SqlItem of(Class<?> clazz, String... pickArgs) {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setClazz(clazz);
        if (pickArgs!=null && pickArgs.length == 0) {
            sqlItem.setPickArgs(new String[]{"*"});
        } else {
            sqlItem.setPickArgs(pickArgs);
        }
        return sqlItem;
    }

    private static SqlItem ofTable(String tableName, String... pickArgs) {
        SqlItem sqlItem = new SqlItem();
        sqlItem.setTableName(tableName);
        if (pickArgs.length == 0) {
            sqlItem.setPickArgs(new String[]{"*"});
        } else {
            sqlItem.setPickArgs(pickArgs);
        }
        return sqlItem;
    }


    /**
     * 条件构造，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     *
     * @param on       需要联表查询的那个字段
     * @param clazz    类对象
     * @param pickArgs 查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem of(String on, Class<?> clazz, String... pickArgs) {
        SqlItem sqlItem = of(clazz, pickArgs);
        sqlItem.setOn(on);
        return sqlItem;
    }

    /**
     * 条件构造，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on         需要联表查询的那个字段
     * @param clazz      类对象
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem of(String on, Class<?> clazz, IWhere whereBuild, String... pickArgs) {
        SqlItem sqlItem = of(on, clazz, pickArgs);
        sqlItem.setWhereBuild(whereBuild);
        return sqlItem;
    }

    /**
     * 条件构造，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on       需要联表查询的那个字段
     * @param name     表名别称 比如 a,b,c
     * @param clazz    类对象
     * @param pickArgs 查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem of(String on, String name, Class<?> clazz, String... pickArgs) {
        SqlItem sqlItem = of(on, clazz, pickArgs);
        sqlItem.setName(name);
        return sqlItem;
    }

    /**
     * 条件构造，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on         需要联表查询的那个字段
     * @param name       表名别称 比如 a,b,c
     * @param clazz      类对象
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem of(String on, String name, Class<?> clazz, IWhere whereBuild, String... pickArgs) {
        SqlItem sqlItem = of(on, name, clazz, pickArgs);
        sqlItem.setWhereBuild(whereBuild);
        return sqlItem;
    }

    /**
     * 条件构造(lambda)，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on       需要联表查询的那个字段
     * @param clazz    类对象
     * @param pickArgs 查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    @SafeVarargs
    public static <T> SqlItem of(SFunction<T, ?> on, Class<?> clazz, SFunction<T, ?>... pickArgs) {
        return of(getName(on), clazz, picks(pickArgs));
    }

    /**
     * 条件构造(lambda)，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on       需要联表查询的那个字段
     * @param name     表名别称 比如 a,b,c
     * @param clazz    类对象
     * @param pickArgs 查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    @SafeVarargs
    public static <T> SqlItem of(SFunction<T, ?> on, String name, Class<?> clazz, SFunction<T, ?>... pickArgs) {
        SqlItem sqlItem = of(on, clazz, pickArgs);
        sqlItem.setName(name);
        return sqlItem;
    }

    /**
     * 条件构造(lambda)，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on         需要联表查询的那个字段
     * @param clazz      类对象
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    @SafeVarargs
    public static <T> SqlItem of(SFunction<T, ?> on, Class<?> clazz, IWhere whereBuild, SFunction<T, ?>... pickArgs) {
        SqlItem sqlItem = of(on, clazz, pickArgs);
        sqlItem.setWhereBuild(whereBuild);
        return sqlItem;
    }

    /**
     * 条件构造(lambda)，没有name会自动推算
     * pickArgs 传空字符串或者null代表不查询这个表的字段,如果什么都不传则代表查全部
     * @param on         需要联表查询的那个字段
     * @param name       表名别称 比如 a,b,c
     * @param clazz      类对象
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    @SafeVarargs
    public static <T> SqlItem of(SFunction<T, ?> on, String name, Class<?> clazz, IWhere whereBuild, SFunction<T, ?>... pickArgs) {
        SqlItem sqlItem = of(on, name, clazz, pickArgs);
        sqlItem.setWhereBuild(whereBuild);
        return sqlItem;
    }


    /**
     * 条件构造直接指定表名，没有name会自动推算
     *
     * @param on        需要联表查询的那个字段
     * @param tableName 表名
     * @param pickArgs  查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem ofTable(String on, String tableName, String... pickArgs) {
        SqlItem sqlItem = ofTable(tableName, pickArgs);
        sqlItem.setOn(on);
        return sqlItem;
    }

    /**
     * 条件构造直接指定表名，没有name会自动推算
     *
     * @param on         需要联表查询的那个字段
     * @param tableName  表名
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem ofTable(String on, String tableName, IWhere whereBuild, String... pickArgs) {
        SqlItem sqlItem = ofTable(on, tableName, pickArgs);
        sqlItem.setWhereBuild(whereBuild);
        return sqlItem;
    }

    /**
     * 条件构造 直接指定表名，没有name会自动推算
     *
     * @param on         需要联表查询的那个字段
     * @param tableName  表名
     * @param name       表别称
     * @param whereBuild on里面的条件构造器 会追加到 on语句里面 比如 on (a.aid = b.bid and (追加到这里))，会自动添加这个表的别名 比如 a b c
     * @param pickArgs   查询的参数可以加name比如 a.xxx、b.xx 也可以不加，同样也支持别名 name1 as name、name2 na
     * @return TableItem
     */
    public static SqlItem ofTable(String on, String tableName, String name, IWhere whereBuild, String... pickArgs) {
        SqlItem sqlItem = ofTable(on, tableName, whereBuild, pickArgs);
        sqlItem.setName(name);
        return sqlItem;
    }
}
