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
package io.github.lbkones.common.utils.xml;

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.common.utils.json.JacksonFormats;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.dataformat.xml.XmlMapper;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 读写 Jackson 3 XML。共享映射器只在类初始化时构建，XML 字段和属性由模型注解决定。
 * 时间格式与公共 JSON 一致，XML 保留自身的数字和二进制映射。
 */
@Slf4j
public class JacksonXmlUtil {

    public static final XmlMapper xmlMapper;

    static {
        var builder = XmlMapper.builder().disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
        JacksonFormats.configureDates(builder);
        xmlMapper = builder.build();
    }

    /**
     * 将 XML 绑定到指定类型。
     *
     * @param xml XML 文本
     * @param clazz 目标类型
     * @param <T> 目标对象类型
     * @return 解析得到的对象
     * @throws JacksonException 文档无效或类型不匹配
     */
    public static <T> T parseXmlToObject(String xml, Class<T> clazz) {
        return xmlMapper.readValue(xml, clazz);
    }

    /**
     * 将 XML 绑定到带有泛型参数的目标类型。
     *
     * @param xml XML 文本
     * @param type 目标类型引用
     * @param <T> 目标对象类型
     * @return 解析得到的对象
     * @throws JacksonException 文档无效或类型不匹配
     */
    public static <T> T parseXmlToObject(String xml, TypeReference<T> type) {
        return xmlMapper.readValue(xml, type);
    }

    /**
     * 按模型上的 Jackson XML 注解序列化对象。
     *
     * @param object 待写入的对象
     * @return XML 文本
     * @throws JacksonException 无法构造 XML
     */
    public static String toXml(Object object) {
        return xmlMapper.writeValueAsString(object);
    }

    @Desc("简单生成一下代码")
    public static void printXmlBean(Class<?> aclass) {
        Field[] fields = ReflectUtil.getFields(aclass);
        for (Field field : fields) {
            String name = field.getName();
            String t = "@JacksonXmlProperty(localName = \"" + StrUtil.toUnderlineCase(name).toUpperCase() + "\")";
            String t2 = "public String \"" + name + "\";";
            System.out.println(t);
            System.out.println(t2);
        }
    }


    public static void checkXml(Object object) {
        if (null != object && !object.getClass().getName().equals("java.lang.Object")) {
            try {
                Field[] fields = ReflectUtil.getFields(object.getClass());
                for (Field field : fields) {
                    if (
                            !Modifier.isStatic(field.getModifiers()) &&
                                    !Modifier.isFinal(field.getModifiers()) &&
                                    !Modifier.isTransient(field.getModifiers())
                    ) {
                        Object fieldValue = ReflectUtil.getFieldValue(object, field);
                        if (Objects.nonNull(fieldValue)) {
                            if (fieldValue instanceof String) {
                                String var1 = (String) fieldValue;
                                if (StrUtil.isNotBlank(var1)) {
                                    String regex = "<!\\[CDATA\\[[\\s\\S]*?]]>";
                                    boolean matches = Pattern.matches(regex, var1);
                                    if (!matches) {
                                        String regex2 = "['\"&<>]";
                                        Pattern compile = Pattern.compile(regex2);
                                        Matcher matcher = compile.matcher(var1);
                                        if (matcher.find()) {
                                            String s = "<![CDATA[" + var1 + "]]>";
                                            ReflectUtil.setFieldValue(object, field, s);
                                        }
                                    }
                                }
                            } else if (fieldValue instanceof Iterable) {
                                Iterable<?> fieldValue1 = (Iterable<?>) fieldValue;
                                if (ListTs.isNotEmpty(fieldValue1)) {
                                    for (Object o : fieldValue1) {
                                        checkXml(o);
                                    }
                                }
                            } else if (fieldValue instanceof Map) {
                                Map<?, ?> fieldValue1 = (Map<?, ?>) fieldValue;
                                if (ListTs.isNotEmpty(fieldValue1)) {
                                    for (Object value : fieldValue1.values()) {
                                        checkXml(value);
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
                log.error("xml检查出现异常--->" + e.getMessage());
            }

        }

    }

}
