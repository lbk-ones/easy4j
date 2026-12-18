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
package io.github.lbkones.base.console;

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.SpringVs;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import java.lang.reflect.Field;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 生成系统参数描述
 */
public class GenSysVarDesc {
    public static void main(String[] args) {
        Field[] fields = ReflectUtil.getFields(EjSysProperties.class);
        for (Field field : fields) {
            String name = field.getName();
            SpringVs annotation = field.getAnnotation(SpringVs.class);
            String value = annotation.desc();
            String lowerCase = StrUtil.toUnderlineCase(name).toLowerCase();
            String replace = SysConstant.PARAM_PREFIX + SP.DOT + lowerCase.replace(SP.UNDERSCORE, SP.DASH);
            String[] strings = annotation.valueEnums();
            List<String> collect = ListTs.asList(strings).stream().filter(StrUtil::isNotBlank).collect(Collectors.toList());
            Class<?> type = field.getType();
            if (type == boolean.class) {
                collect = ListTs.asList("true", "false");
            }
            String join = String.join("|", collect);
            String print = "- **" + replace + "**: " + value;
            if (StrUtil.isNotBlank(join)) {
                print = print + " ("+join+")";
            }
            System.out.println(print);
        }
    }
}
