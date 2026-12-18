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
package io.github.lbkones.context;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;
import java.util.Map;

/**
 * 一个 Spring 容器持有一个组件注册表。主名称保留注册顺序，别名只用于名称查询，
 * 避免同一组件被重复计数。实例锁保护注册、按需加载和类型缓存，不阻塞其他容器。
 * 容器释放后注册表随实例回收，组件本身的关闭仍由注册方负责。
 */
class SingleEasy4J4jContext extends ThreadEasy4jContext implements Easy4jContext {

    private final Map<String, Object> components = MapUtil.newLinkedHashMap();
    private final Map<String, Object> aliases = MapUtil.newHashMap();
    private final Map<Class<?>, List<String>> typeNames = MapUtil.newHashMap();

    /**
     * 使用实现类默认名注册，重复名称保留第一个实例。
     *
     * @param object 待注册的组件，空值忽略
     */
    @Override
    public void register(Object object) {
        register(null, object);
    }

    /**
     * 先检查自定义名称冲突，再一次性写入主名称和别名。
     * 同一实现类有多个实例时，后续实例以显式指定的名称参与类型查找。
     *
     * @param name 自定义名称，空白时只注册默认名
     * @param object 待注册的组件，空值忽略
     * @throws EasyException 自定义名称已使用
     */
    @Override
    public synchronized void register(String name, Object object) {
        if (object == null) {
            return;
        }
        String defaultName = defaultName(object.getClass());
        boolean named = StrUtil.isNotBlank(name) && !defaultName.equals(name);
        if (named) {
            CheckUtils.checkTrue(lookup(name) != null, "上下文名称已被占用：" + name);
        }
        Object existing = lookup(defaultName);
        if (existing == null) {
            components.put(defaultName, object);
            typeNames.clear();
        }
        if (named) {
            /*
             * 别名按对象身份去重。内容相等的两个集合也可能是独立组件。
             */
            if (existing == null || components.values().stream().anyMatch(value -> value == object)) {
                aliases.put(name, object);
            } else {
                components.put(name, object);
                typeNames.clear();
            }
        }
    }

    /**
     * 统一注册与查找的命名规则，匿名类没有简单名时改用二进制名称。
     *
     * @param type 组件类型，不能为空
     * @return 默认名称
     */
    private static String defaultName(Class<?> type) {
        return StrUtil.blankToDefault(StrUtil.lowerFirst(type.getSimpleName()), type.getName());
    }

    /**
     * 在持有实例锁时查询已登记的组件，不触发插件。
     *
     * @param name 主名称或别名
     * @return 已登记的实例，缺失时为 null
     */
    private Object lookup(String name) {
        return components.getOrDefault(name, aliases.get(name));
    }

    /**
     * 在实例锁内按需缓存匹配的主名称。由 JVM 处理父类和多层接口匹配，
     * 保留原有排除公共基类 Object 的约定，不缓存未命中的外部类型。
     *
     * @param type 要查询的非空类型
     * @return 按注册顺序排列的只读名称列表
     */
    private List<String> names(Class<?> type) {
        List<String> cached = typeNames.get(type);
        if (cached != null) {
            return cached;
        }
        List<String> matches = components.entrySet().stream()
                .filter(entry -> type == Object.class
                        ? entry.getValue().getClass() == Object.class : type.isInstance(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
        if (!matches.isEmpty()) {
            typeNames.put(type, matches);
        }
        return matches;
    }

    /**
     * 优先匹配类型的默认名称，再选唯一实现。本地没有实现时才向 SPI 请求。
     *
     * @param type 所需组件类型，传 null 时沿用旧行为返回 null
     * @param <T> 调用方需要的组件类型
     * @return 匹配的组件
     * @throws EasyException 没有实现或存在多个无法区分的实现
     */
    @Override
    public synchronized <T> T get(Class<T> type) {
        if (type == null) {
            return null;
        }
        String name = defaultName(type);
        Object preferred = lookup(name);
        if (type.isInstance(preferred)) {
            return type.cast(preferred);
        }
        List<String> matches = names(type);
        if (matches.isEmpty()) {
            T loaded = ContextPlugins.call(name, type);
            register(loaded);
            matches = names(type);
            CheckUtils.checkTrue(matches.isEmpty(), "上下文中没有找到类型：" + type.getName());
        }
        if (matches.size() > 1) {
            throw EasyException.wrap("上下文存在多个 " + type.getName() + " 实现：" + matches);
        }
        return type.cast(components.get(matches.get(0)));
    }

    /**
     * 按名称查找并校验类型，避免将插件提供的错误类型写入缓存。
     *
     * @param name 主名称或别名
     * @param type 非空的目标类型
     * @param <T> 组件类型
     * @return 对应类型的实例
     * @throws EasyException 名称缺失、目标类型为空或类型不匹配
     */
    @Override
    public synchronized <T> T get(String name, Class<T> type) {
        CheckUtils.notNull(type, "type");
        return type.cast(resolve(name, type));
    }

    /**
     * 按名称或别名查找组件，未命中时允许插件按名称加载。
     *
     * @param name 非空的主名称或别名
     * @return 注册或加载的组件
     * @throws EasyException 名称为空或没有匹配的组件
     */
    @Override
    public synchronized Object get(String name) {
        return resolve(name, null);
    }

    /**
     * 在实例锁内完成名称查询和首次加载，将插件返回值同时关联到请求名称。
     *
     * @param name 请求的组件名称
     * @param type 可选的目标类型，空值表示只按名称查询
     * @return 匹配的非空组件
     * @throws EasyException 未找到组件或类型不匹配
     */
    private Object resolve(String name, Class<?> type) {
        CheckUtils.notNull(name, "name");
        Object value = lookup(name);
        boolean missing = value == null;
        if (missing) {
            value = ContextPlugins.call(name, type);
            CheckUtils.checkTrue(value == null, "上下文中没有找到组件：" + name);
        }
        if (type != null && !type.isInstance(value)) {
            throw EasyException.wrap("上下文组件 " + name + " 的类型不是 " + type.getName());
        }
        if (missing) {
            register(name, value);
        }
        return value;
    }

    /**
     * 返回可修改的有序映射副本，修改映射不会影响注册表。
     *
     * @param type 非空的查询类型
     * @param <T> 组件类型
     * @return 主名称到组件的映射，未命中时为空
     */
    @Override
    public synchronized <T> Map<String, T> getMapOfType(Class<T> type) {
        CheckUtils.notNull(type, "type");
        Map<String, T> result = MapUtil.newLinkedHashMap();
        for (String name : names(type)) {
            result.put(name, type.cast(components.get(name)));
        }
        return result;
    }

    /**
     * 按注册顺序复制主名称，避免调用者通过数组修改缓存。
     *
     * @param type 非空的查询类型
     * @param <T> 组件类型
     * @return 独立的主名称数组，未命中时长度为零
     */
    @Override
    public synchronized <T> String[] getNamesOfType(Class<T> type) {
        CheckUtils.notNull(type, "type");
        return names(type).toArray(String[]::new);
    }
}
