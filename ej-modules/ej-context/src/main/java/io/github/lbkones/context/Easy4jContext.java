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

import java.util.Map;

/**
 * 供框架模块在同一应用内注册和查询组件。每个 Spring 容器持有独立的注册表。
 * 查询自动注册的组件应等待注册完成，组件创建和资源释放由注册方负责。
 * 继承的线程数据按调用线程保存，生命周期与组件不同。
 */
public interface Easy4jContext extends Easy4jContextThread {

    /**
     * 按实现类的默认名登记组件，同名时保留首次注册的对象。
     *
     * @param object 待注册的组件，空值忽略
     */
    void register(Object object);

    /**
     * 登记组件并允许用指定名称查找。相同实例的别名不参与类型计数。
     *
     * @param name 自定义名称，空白时使用默认名
     * @param object 待注册的组件，空值忽略
     * @throws io.github.lbkones.common.exception.EasyException 自定义名称已被占用
     */
    void register(String name, Object object);

    /**
     * 根据主名称或别名查找组件，本地缺失时尝试由插件加载并注册。
     *
     * @param name 非空组件名称
     * @return 对应的组件
     * @throws io.github.lbkones.common.exception.EasyException 名称为空或找不到组件
     */
    Object get(String name);

    /**
     * 按名称查找并验证组件是否实现了指定类型。
     *
     * @param name 非空的主名称或别名
     * @param aClass 所需的非空组件类型
     * @param <T> 调用方希望获得的类型
     * @return 指定类型的组件
     * @throws io.github.lbkones.common.exception.EasyException 参数为空、找不到组件或类型不匹配
     */
    <T> T get(String name, Class<T> aClass);

    /**
     * 优先按类型的默认名称查找，未命中时选择唯一匹配项，缺失时允许插件加载。
     *
     * @param tClass 需要的组件类型，允许为空
     * @param <T> 组件类型
     * @return 匹配的实例，传入空类型时返回 null
     * @throws io.github.lbkones.common.exception.EasyException 未找到实例或多个实现无法区分
     */
    <T> T get(Class<T> tClass);

    /**
     * 按注册顺序查询本地已注册的实现，不触发插件加载。
     *
     * @param tClass 非空的组件类型
     * @param <T> 组件类型
     * @return 主名称到实例的映射副本，未匹配时为空映射
     */
    <T> Map<String, T> getMapOfType(Class<T> tClass);

    /**
     * 列出本地已登记的实现名称，排除指向同一实例的别名。
     *
     * @param tClass 非空的组件类型
     * @param <T> 组件类型
     * @return 按注册顺序排列的名称副本，未匹配时返回空数组
     */
    <T> String[] getNamesOfType(Class<T> tClass);
}
