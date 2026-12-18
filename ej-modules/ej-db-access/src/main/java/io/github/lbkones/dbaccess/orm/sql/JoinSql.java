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
package io.github.lbkones.dbaccess.orm.sql;

import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.LetterProvider;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.SqlItem;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Setter;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/**
 * 以调用方给定的顺序构建联表语句。别名和投影仅在当前调用中解析，
 * 统计、分页和后续查询均可复用原始 SqlWrapper。构建时不持有 JDBC 连接。
 *
 * @author bokun.li
 */
@Setter
public class JoinSql extends AbsISql {

    private static final Pattern ALIAS = Pattern.compile("(?i)^([^\\s]+)\\s+(?:(as)\\s+)?(.+)$");

    boolean isCount;

    /**
     * 只匹配普通联表查询，分页与统计由相应子类处理。
     *
     * @param context 当前语句上下文
     * @param <T> 投影类型
     * @return 是否处理本次查询
     */
    @Override
    public <T> boolean match(RuntimeContext<T> context) {
        return context.getOperateType() == OperateType.SELECT_JOIN;
    }

    /**
     * 将待定界的列与原样保留的结果别名分离。
     *
     * @param pickName 不含结果别名的列
     * @param suffix 空串或带前导空格的别名
     */
    public record As(String pickName, String suffix) {
    }

    /**
     * 兼容空格分隔及大小写混用的 AS 别名。
     *
     * @param pickArg 原始投影列
     * @return 列名和结果别名
     */
    public As handlerAs(String pickArg) {
        String name = pickArg.trim();
        var match = ALIAS.matcher(name);
        if (!match.matches()) return new As(name, "");
        return new As(match.group(1), (match.group(2) == null ? " " : " as ") + match.group(3));
    }

    /**
     * 先预留显式别名，再依次拼装投影、连接与外层条件，按 ON 在前、WHERE 在后的顺序绑定。
     *
     * @param context 含原始表项和方言的语句上下文
     * @param <T> 投影类型
     * @return 预编译的查询语句
     * @throws AccessException 表项和连接符未交替声明、别名重复或缺少连接列
     */
    @Override
    public <T> String build(RuntimeContext<T> context) {
        var wrapper = context.getSqlWrapper();
        var items = wrapper.getSqlItemList();
        Set<String> reserved = SetUtil.newHashSet();
        boolean expectTable = true;
        for (var item : items) {
            if (item == null || item.isJoinSymbol() == expectTable) {
                throw new AccessException("联表查询必须交替声明表和连接符");
            }
            if (expectTable && StrUtil.isNotBlank(item.getName())
                    && !reserved.add(item.getName().toLowerCase(Locale.ROOT))) {
                throw new AccessException("联表别名重复 " + item.getName());
            }
            expectTable = !expectTable;
        }
        if (expectTable) throw new AccessException("联表查询缺少表项");

        var names = new LetterProvider(reserved);
        SQL sql = new SQL();
        List<Object> args = ListTs.newArrayList();
        String join = null;
        String previousAlias = null;
        SqlItem previous = null;
        boolean selected = false;
        var access = context.getAccessUtils();
        for (var item : items) {
            if (item.isJoinSymbol()) {
                join = item.getJoin();
                if (StrUtil.isBlank(join)) throw new AccessException("连接符不能为空");
                continue;
            }
            String alias = StrUtil.isBlank(item.getName()) ? names.next() : item.getName();
            if (alias == null) throw new AccessException("自动别名已用完，请显式指定表别名");
            String table = item.getTableName();
            if (StrUtil.isBlank(table)) table = access.getTableName(item.getClazz(), context.getDialect());
            if (StrUtil.isBlank(table)) throw new AccessException("联表查询缺少表名或实体");
            if (!isCount && item.getPickArgs() != null) {
                for (String pick : item.getPickArgs()) {
                    if (StrUtil.isBlank(pick)) continue;
                    var parsed = handlerAs(pick);
                    sql.SELECT(qualified(context, alias, parsed.pickName()) + parsed.suffix());
                    selected = true;
                }
            }
            if (previous == null) {
                sql.FROM(table + " " + alias);
            } else {
                StringJoiner on = new StringJoiner(" and ", " on (", ")");
                on.add(qualified(context, previousAlias, previous.getOn())
                        + " = " + qualified(context, alias, item.getOn()));
                appendFilter(context, args, on, previousAlias, previous.getWhereBuild());
                appendFilter(context, args, on, alias, item.getWhereBuild());
                sql.JOIN_CLAUSE(join + " " + table + " " + alias + on);
            }
            previous = item;
            previousAlias = alias;
        }

        context.setGrouped(false);
        if (wrapper.getWhereBuild() != null) {
            access.parseWhere(wrapper.getWhereBuild(), context);
            args.addAll(context.getWhereArgs());
            sql.CONDITIONS(context.getWhereSql());
            if (!isCount) sql.LAST(context.getLastSql());
        }
        context.setWhereArgs(args);
        if (isCount) {
            if (context.isGrouped()) {
                return new SQL().SELECT("count(1)").FROM("(" + sql.SELECT("1 as ej_group") + ") ej_groups").toString();
            }
            sql.SELECT("count(1)");
        } else if (!selected) {
            throw new AccessException("联表查询至少需要一个投影列");
        }
        return sql.toString();
    }

    /**
     * 只转换列名部分，保留当前表别名和通配符。
     *
     * @param context 提供命名策略和定界规则
     * @param alias 当前表别名
     * @param name 连接列或投影列，可带原表前缀
     * @return 以当前别名限定的列
     * @throws AccessException 缺少连接列
     */
    private String qualified(RuntimeContext<?> context, String alias, String name) {
        if (StrUtil.isBlank(name)) throw new AccessException("缺少连接列 " + alias);
        String column = name.substring(name.lastIndexOf('.') + 1);
        var access = context.getAccessUtils();
        String escaped = "*".equals(column) ? column : access.sqlNameEscape(access.fn(column), context.getDialect(), false);
        return alias + "." + escaped;
    }

    /**
     * 渲染一侧的 ON 过滤条件，不将排序、投影或表前缀带到后续语句。
     *
     * @param context 当前查询上下文
     * @param args 本次执行的参数列表
     * @param on 当前连接的谓词
     * @param alias 过滤条件所属的表别名
     * @param filter 可为空的表内条件
     */
    private void appendFilter(RuntimeContext<?> context, List<Object> args, StringJoiner on,
                              String alias, IWhere filter) {
        if (filter == null) return;
        String previous = context.getArgNamePrefix();
        try {
            context.setArgNamePrefix(alias);
            String condition = filter.buildQuery(args, context, true);
            if (StrUtil.isNotBlank(condition)) on.add("(" + condition + ")");
        } finally {
            context.setArgNamePrefix(previous);
        }
    }
}
