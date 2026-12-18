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
package io.github.lbkones.dbaccess.orm.base;

import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.bean.LambdaUtil;
import io.github.lbkones.pure.bean.SFunction;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Getter;
import org.springframework.core.ResolvableType;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 业务服务基类。子类在构造器中传入 Spring 扫描得到的具体 Mapper，
 * 通过继承的方法完成常规读写，也可以直接调用具体 Mapper 的自定义方法。
 * 只保存不可变的类型和代理引用，允许作为单例使用，不保存查询状态或持有连接。
 *
 * @param <M> 绑定同一实体的业务 Mapper 类型
 * @param <T> 业务实体类型，由具体服务子类指定
 */
@Getter
public abstract class ServiceImpl<M extends IDBAccessBase<T>, T> implements IService<T> {

    protected final M baseMapper;
    private final Class<T> entityClass;

    /**
     * 初始化服务，并沿实际服务的继承链解析实体类型。无需从 JDK 代理类猜测泛型。
     *
     * @param baseMapper 当前服务使用的非空 Mapper
     * @throws IllegalArgumentException 未注入 Mapper 或子类没有绑定具体实体
     */
    @SuppressWarnings("unchecked")
    protected ServiceImpl(M baseMapper) {
        this.baseMapper = Assert.notNull(baseMapper, "baseMapper 不能为空");
        Class<?> type = ResolvableType.forClass(getClass()).as(ServiceImpl.class).resolveGeneric(1);
        if (type == null || type == Object.class) {
            throw new IllegalArgumentException("服务未绑定具体实体 " + getClass().getName());
        }
        this.entityClass = (Class<T>) type;
    }

    /**
     * 从实体访问器提取 Java 属性名，用于构建业务筛选白名单。
     * 显式指定了其他列名时，白名单值应使用实际映射列。
     *
     * @param getter 当前实体的属性访问器引用
     * @return 对应的实体属性名
     */
    protected String getFn(SFunction<T, ?> getter) {
        return LambdaUtil.getFieldName(getter);
    }

    /**
     * 将页面的多组筛选项按与关系组合为新查询。每项依次提供字段、操作符和值，
     * 区间另传上界。业务层先校验并转换参数类型，列名只从服务端白名单取值。
     * 同一列和操作符不能重复，防止构造器去重后悄悄丢失过滤条件。
     *
     * @param keys 已校验类型的筛选项，空集合表示没有额外筛选
     * @param columns 业务字段名到可信 ORM 列名的映射，禁止由请求方提供
     * @return 独立的查询构造器，调用方仍需附加业务权限范围
     * @throws AccessException 字段、操作符、值或筛选项格式不合法
     */
    protected IWhereBuild parseKeysToQuery(List<? extends List<?>> keys, Map<String, String> columns) {
        IWhereBuild where = WhereBuild.get();
        if (ListTs.isEmpty(keys)) {
            return where;
        }
        for (List<?> key : keys) {
            if (key == null || key.size() < 3 || !(key.get(0) instanceof String name)
                    || !(key.get(1) instanceof String operator)) {
                throw new AccessException("筛选项需要字段、操作符和值");
            }
            String column = columns.get(name);
            if (StrUtil.isBlank(column)) {
                throw new AccessException("不允许的筛选字段 " + name);
            }
            Object value = key.get(2);
            if (value == null || key.size() != ("between".equals(operator) ? 4 : 3)) {
                throw new AccessException("筛选参数不完整 " + name);
            }
            int size = where.getConditions().size();
            switch (operator) {
                case "eq" -> where.eq(column, value);
                case "ne" -> where.ne(column, value);
                case "gt" -> where.gt(column, value);
                case "gte" -> where.gte(column, value);
                case "lt" -> where.lt(column, value);
                case "lte" -> where.lte(column, value);
                case "like" -> where.like(column, value.toString());
                case "likeLeft" -> where.likeLeft(column, value.toString());
                case "likeRight" -> where.likeRight(column, value.toString());
                case "in" -> {
                    if (!(value instanceof Collection<?> values) || values.isEmpty()) {
                        throw new AccessException("in 需要非空集合");
                    }
                    where.in(column, values);
                }
                case "between" -> {
                    if (key.get(3) == null) {
                        throw new AccessException("between 缺少上界");
                    }
                    where.between(column, value, key.get(3));
                }
                default -> throw new AccessException("不支持的筛选操作 " + operator);
            }
            if (size == where.getConditions().size()) {
                throw new AccessException("重复的筛选条件 " + name + " " + operator);
            }
        }
        return where;
    }
}
