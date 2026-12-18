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
package io.github.lbkones.rpc.integrated.spring;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.util.ClassUtils;

import java.util.Map;
import java.util.Set;

/**
 * handler RpcService annotation
 * 扫描标注了RpcService注解的实现类
 *
 * @author bokun
 * @since 2.0.1
 */
public class SpringRpcServiceProcessor implements ImportBeanDefinitionRegistrar, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClassMetadata, BeanDefinitionRegistry registry) {
        Map<String, Object> annotationAttributes = importingClassMetadata.getAnnotationAttributes(EnableEasy4jRpc.class.getName());
        /*
         * 此时 RPC 集成尚未启动，直接从当前应用的统一配置读取提供方开关。
         */
        if (Easy4j.getEjSysPropertiesFromEnv(environment).getRpc().getServer().isDisabled()) {
            return;
        }
        if (null != annotationAttributes) {
            Object orDefault = annotationAttributes.getOrDefault(BeanImport.BASE_PACKAGE, new String[]{});
            String[] orDefault1 = (String[]) orDefault;
            if (orDefault1 == null || orDefault1.length == 0) {
                orDefault1 = new String[]{ClassUtils.getPackageName(importingClassMetadata.getClassName())};
            }
            for (String basePackage : orDefault1) {
                ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
                scanner.addIncludeFilter(new AnnotationTypeFilter(RpcService.class,true,true));
                Set<BeanDefinition> candidateComponents = scanner.findCandidateComponents(basePackage);
                for (BeanDefinition candidateComponent : candidateComponents) {
                    String beanClassName = candidateComponent.getBeanClassName();
                    try {
                        Class<?> aClass = Class.forName(beanClassName);
                        // 应该不可能是接口 但是严谨起见 还是判断一下
                        if (aClass.isInterface()) {
                            continue;
                        }
                        // dynamic registry bean
                        if (!isBeanRegistry(aClass,registry)) {
                            String s = StrUtil.lowerFirst(aClass.getSimpleName());
                            BeanDefinition beanDefinition = BeanDefinitionBuilder.genericBeanDefinition(aClass)
                                    .getBeanDefinition();
                            registry.registerBeanDefinition(s,beanDefinition);
                        }
                    } catch (ClassNotFoundException e) {
                        throw new RuntimeException(e);
                    }
                }

            }


        }
    }

    public boolean isBeanRegistry(Class<?> aclass,BeanDefinitionRegistry registry){
        if (registry.containsBeanDefinition(StrUtil.lowerFirst(aclass.getSimpleName())) || registry.containsBeanDefinition(aclass.getName())) {
            return true;
        }
        return aclass.isAnnotationPresent(Service.class) || aclass.isAnnotationPresent(Component.class) || aclass.isAnnotationPresent(Repository.class);
    }
}
