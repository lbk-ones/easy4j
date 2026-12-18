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
package io.github.lbkones.schedule;

import org.springframework.context.annotation.Import;
import java.lang.annotation.*;

/**
 * 启用调度计划和处理器扫描，工作节点仅注册处理器。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(ScheduleJobProcessor.class)
public @interface EnableEasy4jSchedule {

    /**
     * 指定扫描的包路径。
     *
     * @return 未指定时使用启用类所在包及其子包
     */
    String[] basePackages() default {};
}
