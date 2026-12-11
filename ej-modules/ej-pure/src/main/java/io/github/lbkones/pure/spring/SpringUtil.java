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
package io.github.lbkones.pure.spring;

import io.github.lbkones.pure.bean.TypeReference;

import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.ResolvableType;

import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextClosedEvent;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 提供 Spring 容器和环境的静态访问。通过 @Import(SpringUtil.class) 或 Bean 注册启用，
 * 多个容器依次注册时使用最近注册的容器。关闭事件仅清理自身持有的绑定。
 */
public final class SpringUtil implements ApplicationContextAware, ApplicationListener<ContextClosedEvent> {
    private static final AtomicReference<ApplicationContext> CONTEXT = new AtomicReference<>();

    /**
     * 创建由 Spring 管理的容器绑定组件。
     */
    public SpringUtil() {
    }

    /**
     * 绑定 Spring 用于查找 Bean 和发布事件的容器。
     *
     * @param context 非空容器，由 Spring 在创建 Bean 时提供
     */
    @Override
    public void setApplicationContext(ApplicationContext context) {
        CONTEXT.set(Objects.requireNonNull(context, "Spring 容器"));
    }

    /**
     * 收到关闭事件时解除对应的静态绑定。
     *
     * @param event 非空容器关闭事件
     */
    @Override
    public void onApplicationEvent(ContextClosedEvent event) {
        CONTEXT.compareAndSet(event.getApplicationContext(), null);
    }

    /**
     * 查询已注册的 Spring 容器。
     *
     * @return 当前容器，未注册或已关闭时返回 null
     */
    public static ApplicationContext getApplicationContext() {
        return CONTEXT.get();
    }

    /**
     * 按类型取得唯一或首选 Bean。
     *
     * @param type 非空类型
     * @param <T> Bean 类型
     * @return Spring 解析出的 Bean
     * @throws IllegalStateException 容器尚未注册时抛出
     */
    public static <T> T getBean(Class<T> type) {
        return requireContext().getBean(type);
    }

    /**
     * 按名称取得 Bean。
     *
     * @param name 非空 Bean 名称
     * @return Spring 解析出的 Bean
     * @throws IllegalStateException 容器尚未注册时抛出
     */
    public static Object getBean(String name) {
        return requireContext().getBean(name);
    }

    /**
     * 按名称和类型取得 Bean。
     *
     * @param name 非空 Bean 名称
     * @param type 非空 Bean 类型
     * @param <T> Bean 类型
     * @return Spring 解析出的 Bean
     */
    public static <T> T getBean(String name, Class<T> type) {
        return requireContext().getBean(name, type);
    }

    /**
     * 查找当前容器中匹配类型的 Bean。
     *
     * @param type 非空 Bean 类型
     * @param <T> Bean 类型
     * @return 以 Bean 名称为键的查找结果
     */
    public static <T> Map<String, T> getBeansOfType(Class<T> type) {
        return requireContext().getBeansOfType(type);
    }

    /**
     * 从 Spring 环境读取配置属性。
     *
     * @param key 非空属性名称
     * @return 属性值，属性不存在时返回 null
     */
    public static String getProperty(String key) {
        return requireContext().getEnvironment().getProperty(key);
    }

    /**
     * 从已绑定容器读取并转换配置。容器尚未启动时使用指定默认值。
     *
     * @param key 非空属性名
     * @param type 非空目标类型
     * @param fallback 无有效值时返回的默认值
     * @param <T> 目标类型
     * @return 属性值或默认值
     */
    public static <T> T getProperty(String key, Class<T> type, T fallback) {
        ApplicationContext context = getApplicationContext();
        return context == null ? fallback : context.getEnvironment().getProperty(key, type, fallback);
    }

    /**
     * 将对象作为事件发布给当前 Spring 容器。
     *
     * @param event 非空事件对象
     */
    public static void publishEvent(Object event) {
        requireContext().publishEvent(event);
    }


    /**
     * 取得已绑定容器的按类型查询入口。
     *
     * @return 当前容器提供的 Bean 工厂
     */
    public static ListableBeanFactory getBeanFactory() {
        return requireContext();
    }

    /**
     * 取得可注册单例的底层工厂。
     *
     * @return 当前容器持有的可配置 Bean 工厂
     * @throws IllegalStateException 容器尚未绑定或无法配置时抛出
     */
    public static ConfigurableListableBeanFactory getConfigurableBeanFactory() {
        if (requireContext() instanceof ConfigurableApplicationContext context) {
            return context.getBeanFactory();
        }
        throw new IllegalStateException("当前 Spring 容器未提供可配置 Bean 工厂");
    }

    /**
     * 根据类型与显式构造参数请求 Bean。
     *
     * @param type 非空 Bean 类型
     * @param args 构造器或工厂方法参数，可包含空值
     * @param <T> Bean 类型
     * @return 容器解析出的对象
     */
    public static <T> T getBean(Class<T> type, Object... args) {
        return requireContext().getBean(type, args);
    }

    /**
     * 根据名称与显式构造参数请求 Bean。
     *
     * @param name 非空 Bean 名称
     * @param args 构造器或工厂方法参数，可包含空值
     * @return 容器解析出的对象
     */
    public static Object getBean(String name, Object... args) {
        return requireContext().getBean(name, args);
    }

    /**
     * 根据包含泛型参数的类型查找 Bean。
     *
     * @param type 非空完整类型引用
     * @param <T> Bean 类型
     * @return 按泛型签名匹配的 Bean
     */
    public static <T> T getBean(TypeReference<T> type) {
        return requireContext().<T>getBeanProvider(ResolvableType.forType(type.getType())).getObject();
    }

    /**
     * 查询当前容器中可匹配给定类型的 Bean 名称。
     *
     * @param type 非空查询类型
     * @return 匹配的名称数组
     */
    public static String[] getBeanNamesForType(Class<?> type) {
        return requireContext().getBeanNamesForType(type);
    }

    /**
     * 读取字符串配置，配置或容器缺失时使用默认值。
     *
     * @param key 非空配置键
     * @param fallback 默认值，可为空
     * @return 配置值或默认值
     */
    public static String getProperty(String key, String fallback) {
        return getProperty(key, String.class, fallback);
    }

    /**
     * 查询 Spring 配置的应用名称。
     *
     * @return 应用名称，缺失时返回 null
     */
    public static String getApplicationName() {
        return getProperty("spring.application.name", (String) null);
    }

    /**
     * 查询当前已激活的 Spring Profile。
     *
     * @return 已激活名称，未绑定容器时返回空数组
     */
    public static String[] getActiveProfiles() {
        ApplicationContext context = getApplicationContext();
        return context == null ? new String[0] : context.getEnvironment().getActiveProfiles();
    }

    /**
     * 读取第一个已激活的 Profile。
     *
     * @return 第一个名称，无激活项时返回 null
     */
    public static String getActiveProfile() {
        String[] profiles = getActiveProfiles();
        return profiles.length == 0 ? null : profiles[0];
    }

    /**
     * 对给定对象执行依赖注入并注册为当前工厂的单例。
     *
     * @param name 非空且尚未使用的单例名称
     * @param bean 非空待注册对象
     * @param <T> 对象类型
     */
    public static <T> void registerBean(String name, T bean) {
        ConfigurableListableBeanFactory factory = getConfigurableBeanFactory();
        factory.autowireBean(bean);
        factory.registerSingleton(name, bean);
    }

    /**
     * 销毁指定名称的单例及其已登记的依赖关系。
     *
     * @param name 非空单例名称
     * @throws IllegalStateException 底层工厂不支持此操作时抛出
     */
    public static void unregisterBean(String name) {
        if (getConfigurableBeanFactory() instanceof DefaultSingletonBeanRegistry registry) {
            registry.destroySingleton(name);
        } else {
            throw new IllegalStateException("当前 Bean 工厂不支持按名称销毁单例");
        }
    }

    /**
     * 取得可供此次调用使用的容器绑定。
     *
     * @return 已注册的容器
     * @throws IllegalStateException 容器尚未注册时抛出
     */
    private static ApplicationContext requireContext() {
        ApplicationContext context = getApplicationContext();
        if (context == null) {
            throw new IllegalStateException("Spring 容器尚未绑定，请注册 SpringUtil");
        }
        return context;
    }
}
