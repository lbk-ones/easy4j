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
package easy4j.infra.common.annotations;


import java.lang.annotation.*;

/**
 * 为类型、字段或方法补充运行时可读取的说明，例如业务状态码的默认文案。
 * 保留原注解类型，使用该注解的反射调用可继续读取同一类型的元数据。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Desc {

    /**
     * 返回被标注元素的说明文本。
     *
     * @return 说明文本，未设置时为空字符串
     */
    String value() default "";
}
