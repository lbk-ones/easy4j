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
package io.github.lbkones.common.utils;

import io.github.lbkones.pure.bean.ReflectUtil;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证反射工具通过公开入口处理继承成员、私有成员以及重载规则。
 */
class ReflectUtilTest {

    /**
     * 验证字段按子类优先查找，同一索引多次读取可复用，字段数组可单独修改。
     */
    @Test
    void readsAndWritesPrivateInheritedAndStaticFields() {
        Target target = ReflectUtil.newInstance(Target.class, 3);
        Field value = ReflectUtil.getField(Target.class, "value");
        assertThat(ReflectUtil.getField(Target.class, "value")).isSameAs(value);
        assertThat(ReflectUtil.getFieldName(value)).isEqualTo("value");

        ReflectUtil.setFieldValue(target, value, "7");
        assertThat(ReflectUtil.getFieldValue(target, "value")).isEqualTo(7L);
        assertThat(ReflectUtil.getFieldValue(target, "name")).isEqualTo("parent");
        assertThat(ReflectUtil.getStaticFieldValue(ReflectUtil.getField(Target.class, "TAG"))).isEqualTo("static");
        assertThat(ReflectUtil.getFieldValue(Target.class, "TAG")).isEqualTo("static");
        assertThat(ReflectUtil.getFieldValue(target, "missing")).isNull();

        Field[] fields = ReflectUtil.getFields(Target.class);
        fields[0] = null;
        assertThat(ReflectUtil.getFields(Target.class)).doesNotContainNull();
    }

    /**
     * 验证方法查找支持空实参、装箱匹配、可变参数以及静态访问。
     */
    @Test
    void resolvesOverloadsAndSupportsExpandedAndPackedVarargs() {
        Target target = ReflectUtil.newInstance(Target.class, 1L);
        assertThat(ReflectUtil.<String>invoke(target, "select", "text")).isEqualTo("string");
        assertThat(ReflectUtil.<String>invoke(target, "select", (Object) null)).isEqualTo("string");
        assertThat(ReflectUtil.<String>invoke(target, "number", 4)).isEqualTo("integer");
        assertThat(ReflectUtil.<String>invoke(target, "join", "prefix", "a", "b")).isEqualTo("prefix:a,b");
        assertThat(ReflectUtil.<String>invoke(target, "join", "prefix", new String[]{"a", "b"}))
                .isEqualTo("prefix:a,b");
        assertThat(ReflectUtil.<String>invoke(target, "variant")).isEqualTo("string");
        assertThat(ReflectUtil.<String>invoke(Target.class, "staticMethod")).isEqualTo("static");
        assertThat(ReflectUtil.getMethodIgnoreCase(Target.class, "SELECT", String.class)).isNotNull();
    }

    /**
     * 验证重载歧义显式报错，目标方法抛出的原因可供调用方诊断。
     */
    @Test
    void preservesInvocationFailuresAndReportsAmbiguousCalls() {
        Target target = ReflectUtil.newInstance(Target.class, 1L);
        assertThatThrownBy(() -> ReflectUtil.invoke(target, "ambiguous", (Object) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("多个匹配");
        assertThatThrownBy(() -> ReflectUtil.invoke(target, "fail"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(ReflectUtil.getMethod(Target.class, "absent")).isNull();
    }

    /**
     * 声明藏在父类中的私有字段，供继承查找测试使用。
     */
    private static class Parent {
        private String name = "parent";
    }

    /**
     * 通过不同形参和可访问性组合覆盖反射调用边界。
     */
    private static final class Target extends Parent {
        private static final String TAG = "static";
        private long value;

        /**
         * 用初始值构造测试实例。
         *
         * @param value 基本类型字段初始值
         */
        private Target(long value) {
            this.value = value;
        }

        /**
         * 定义字符串重载。
         *
         * @param value 允许为空的字符串实参
         * @return 字符串重载的标记
         */
        private String select(String value) {
            return "string";
        }

        /**
         * 定义通用引用重载。
         *
         * @param value 允许为空的对象实参
         * @return 通用重载的标记
         */
        private String select(Object value) {
            return "object";
        }

        /**
         * 定义包装类重载。
         *
         * @param value 允许为空的包装类型实参
         * @return 包装类型重载的标记
         */
        private String number(Integer value) {
            return "integer";
        }

        /**
         * 定义基本类型重载。
         *
         * @param value 基本类型实参
         * @return 基本类型重载的标记
         */
        private String number(int value) {
            return "int";
        }

        /**
         * 将固定参数和可变参数拼接，便于验证实参数组内容。
         *
         * @param prefix 前缀
         * @param values 可变参数内容
         * @return 按输入顺序拼接的文本
         */
        private String join(String prefix, String... values) {
            return prefix + ":" + String.join(",", values);
        }

        /**
         * 定义接受任意引用类型的可变参数重载。
         *
         * @param values 可变参数内容
         * @return 通用重载的标记
         */
        private String variant(Object... values) {
            return "object";
        }

        /**
         * 定义更具体的字符串可变参数重载。
         *
         * @param values 可变参数内容
         * @return 字符串重载的标记
         */
        private String variant(String... values) {
            return "string";
        }

        /**
         * 返回静态字段用于验证无须实例的反射调用。
         *
         * @return 静态字段值
         */
        private static String staticMethod() {
            return TAG;
        }

        /**
         * 定义参与空参数歧义测试的字符串重载。
         *
         * @param value 允许为空的字符串参数
         */
        private void ambiguous(String value) {
        }

        /**
         * 定义参与空参数歧义测试的整数重载。
         *
         * @param value 允许为空的整数参数
         */
        private void ambiguous(Integer value) {
        }

        /**
         * 模拟调用目标自身错误。
         *
         * @throws IllegalStateException 每次调用均抛出固定异常
         */
        private void fail() {
            throw new IllegalStateException("target failure");
        }
    }
}
