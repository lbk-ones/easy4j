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
package io.github.lbkones.dbaccess.orm.mapper;

import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.RuntimeBeanReference;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.context.ResourceLoaderAware;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

import java.beans.Introspector;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 仅扫描指定包内独立声明的 ORM 子接口。登记阶段不创建数据源或实例化业务组件，
 * 通过 FactoryBean 的对象类型属性支持按接口注入及提前类型检查。
 */
final class OrmMapperRegistrar implements ImportBeanDefinitionRegistrar, ResourceLoaderAware {
    private ResourceLoader loader;

    /**
     * 复用当前应用的资源与类加载器，兼容可执行 JAR。
     *
     * @param resourceLoader Spring 提供的资源加载器
     */
    @Override
    public void setResourceLoader(ResourceLoader resourceLoader) {
        loader = resourceLoader;
    }

    /**
     * 解析扫描声明并绑定各自的 ORM 引用，重叠包只处理一次，遇到重名时拒绝静默覆盖。
     *
     * @param metadata 启用扫描的配置类元数据
     * @param registry 当前应用注册表
     * @throws StartupFailure.InvalidState 扫描包名为空或生成的 Bean 名已被占用
     */
    @Override
    public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
        var scan = metadata.getAnnotations().get(OrmMapperScan.class);
        Set<String> packages = new LinkedHashSet<>(List.of(scan.getStringArray("value")));
        for (Class<?> marker : scan.getClassArray("basePackageClasses")) {
            packages.add(marker.getPackageName());
        }
        if (packages.isEmpty()) packages.add(ClassUtils.getPackageName(metadata.getClassName()));
        String ref = scan.getString("dbAccessRef");
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            /**
             * Spring 默认只选择具体类，此处只接受可独立加载的接口。
             *
             * @param definition 扫描到的类定义
             * @return 是否可作为 Mapper 候选
             */
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                var type = definition.getMetadata();
                return type.isIndependent() && type.isInterface() && !type.isAnnotation();
            }
        };
        scanner.setResourceLoader(loader);
        scanner.addIncludeFilter(new AssignableTypeFilter(IDBAccessBase.class));
        Set<Class<?>> registered = new LinkedHashSet<>();
        for (String base : packages) {
            /*
             * 未指定扫描范围时沿用配置类所在包。显式空白或默认包会扩大扫描范围，
             * 必须在扫描前指出需要修改的配置类。
             */
            if (StrUtil.isBlank(base)) {
                throw new StartupFailure.InvalidState(
                        "配置类 " + metadata.getClassName() + " 的 @OrmMapperScan 扫描包名为空。",
                        "在 @OrmMapperScan 中填写非空包名，或通过 basePackageClasses 指定 Mapper 所在包的标记类。");
            }
            for (var candidate : scanner.findCandidateComponents(base)) {
                Class<?> mapper = ClassUtils.resolveClassName(candidate.getBeanClassName(), loader.getClassLoader());
                if (mapper.getTypeParameters().length != 0 || !registered.add(mapper)) continue;
                String name = Introspector.decapitalize(mapper.getSimpleName());
                if (registry.isBeanNameInUse(name)) {
                    throw new StartupFailure.InvalidState(
                            "无法注册 Mapper 接口 " + mapper.getName() + "，Bean 名 " + name + " 已被占用。",
                            "检查 @OrmMapperScan 的扫描范围，移除重复注册，或重命名同名的 Mapper 接口或 Bean。");
                }
                var definition = new RootBeanDefinition(OrmMapperFactoryBean.class);
                definition.setAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE, mapper);
                definition.getConstructorArgumentValues().addIndexedArgumentValue(0, mapper);
                definition.getConstructorArgumentValues().addIndexedArgumentValue(1, StrUtil.isBlank(ref)
                        ? new RuntimeBeanReference(IDBAccess.class) : new RuntimeBeanReference(ref));
                registry.registerBeanDefinition(name, definition);
            }
        }
    }
}
