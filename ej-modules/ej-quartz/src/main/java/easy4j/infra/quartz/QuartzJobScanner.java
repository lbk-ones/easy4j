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
package easy4j.infra.quartz;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.util.Set;

/**
 * 扫描带@Easy4jQzJob注解的类
 */
public class QuartzJobScanner {

    /**
     * 扫描指定包下所有带@Easy4jQzJob注解的类
     */
    public static Set<BeanDefinition> scan(String basePackage) {
        // 创建类路径扫描器
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        // 添加注解过滤器（只扫描带@Easy4jQzJob的类）
        scanner.addIncludeFilter(new AnnotationTypeFilter(Easy4jQzJob.class));

        // 扫描指定包
        return scanner.findCandidateComponents(basePackage);
    }
}
