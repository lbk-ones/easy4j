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

import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.springframework.context.annotation.ImportSelector;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * @author bokun
 * @since 2.0.1
 */
public class BeanImport implements ImportSelector {
    /**
     * 启动注解中声明服务扫描范围的属性名。
     */
    static final String BASE_PACKAGE = "basePackage";
    /**
     * 启动注解中声明可序列化业务模型范围的属性名。
     */
    private static final String DOMAIN_PACKAGE = "domainPackage";


    private static final List<String> basePackages = new ArrayList<>();
    private static final List<String> domainPackages = new ArrayList<>();

    public static List<String> getBasePackages() {
        return basePackages.stream().distinct().collect(Collectors.toList());
    }
    public static List<String> getDomainPackages() {
        return domainPackages.stream().distinct().collect(Collectors.toList());
    }

    @Override
    public String[] selectImports(AnnotationMetadata importingClassMetadata) {
        Map<String, Object> annotationAttributes = importingClassMetadata.getAnnotationAttributes(EnableEasy4jRpc.class.getName());
        if (annotationAttributes != null) {
            Object o = annotationAttributes.getOrDefault(BASE_PACKAGE, new String[]{});
            Object o2 = annotationAttributes.getOrDefault(DOMAIN_PACKAGE, new String[]{});
            String[] o1 = (String[]) o;
            String[] o22 = (String[]) o2;
            if (o1 != null && o1.length > 0) {
                Collections.addAll(basePackages, o1);
            } else {
                String basePackage = ClassUtils.getPackageName(importingClassMetadata.getClassName());
                basePackages.add(basePackage);
            }
            if (o22 != null && o22.length > 0) {
                Collections.addAll(domainPackages, o22);
            } else {
                String basePackage = ClassUtils.getPackageName(importingClassMetadata.getClassName());
                domainPackages.add(basePackage);
            }
        }

        return new String[]{SpringIntegrated.class.getName()};
    }
}
