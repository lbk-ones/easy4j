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
     * @throws IllegalStateException 使用默认包或 Bean 名冲突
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
            if (StrUtil.isBlank(base)) throw new IllegalStateException("请指定非空的 Mapper 扫描包");
            for (var candidate : scanner.findCandidateComponents(base)) {
                Class<?> mapper = ClassUtils.resolveClassName(candidate.getBeanClassName(), loader.getClassLoader());
                if (mapper.getTypeParameters().length != 0 || !registered.add(mapper)) continue;
                String name = Introspector.decapitalize(mapper.getSimpleName());
                if (registry.isBeanNameInUse(name)) {
                    throw new IllegalStateException("Mapper 名称已占用 " + name + "，接口 " + mapper.getName());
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
