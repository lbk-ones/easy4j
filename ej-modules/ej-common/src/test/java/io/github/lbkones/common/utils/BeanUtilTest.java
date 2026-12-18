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

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 从工具类所在包以外验证公开属性拷贝的默认行为和可复用配置。
 */
class BeanUtilTest {

    /**
     * 默认复制允许用空引用覆盖目标字段，并保留目标基本类型字段的原值。
     */
    @Test
    void defaultCopyWritesNullsAndConvertsValuesIntoExistingBean() {
        TestBean target = new TestBean();
        target.displayName = "原值";
        target.rank = 7;
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("display_name", null);
        input.put("score", "12");
        input.put("rank", null);

        BeanUtil.copyProperties(input, target);

        assertThat(target.displayName).isNull();
        assertThat(target.score).isEqualTo(12);
        assertThat(target.rank).isEqualTo(7);
        BeanUtil.copyProperties(null, target);
        assertThat(target.score).isEqualTo(12);
    }

    /**
     * 从源名和目标名排除属性，并跳过原始空值和类型转换产生的空值。
     * 调用方修改创建配置用的集合时，验证已经创建的规则不受影响。
     */
    @Test
    void configuredCopyIgnoresNullsAndBothFormsOfPropertyNames() {
        Set<String> excluded = new HashSet<>(Set.of("displayName", "audit_user"));
        CopyOptions options = new CopyOptions(true, true, excluded);
        excluded.clear();
        TestBean target = new TestBean();
        target.displayName = "原名称";
        target.auditUser = "原操作人";
        target.note = "原备注";
        target.score = 7;
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("display_name", "新名称");
        input.put("audit_user", "新操作人");
        input.put("note", null);
        input.put("score", "");
        input.put("rank", "3");

        BeanUtil.copyProperties(input, target, options);

        assertThat(target.displayName).isEqualTo("原名称");
        assertThat(target.auditUser).isEqualTo("原操作人");
        assertThat(target.note).isEqualTo("原备注");
        assertThat(target.score).isEqualTo(7);
        assertThat(target.rank).isEqualTo(3);
    }

    /**
     * 禁止覆盖时，只填充可确认未赋值的属性，保留基本类型和只写属性的原值。
     */
    @Test
    void copyWithoutOverwriteOnlyFillsReadableNullProperties() {
        TestBean source = new TestBean();
        source.displayName = "新名称";
        source.note = "新备注";
        source.rank = 5;
        TestBean target = new TestBean();
        target.displayName = "原名称";
        target.setWriteOnly("原值");

        CopyOptions options = new CopyOptions(false, false, Set.of());
        BeanUtil.copyProperties(source, target, options);
        BeanUtil.copyProperties(Map.of("writeOnly", "新值"), target, options);

        assertThat(target.displayName).isEqualTo("原名称");
        assertThat(target.note).isEqualTo("新备注");
        assertThat(target.rank).isZero();
        assertThat(target.writeOnly).isEqualTo("原值");
    }

    /**
     * 验证两类来源写入目标映射时都应用排除、忽略空值与保留已有值的规则。
     */
    @Test
    void configuredCopyAppliesOptionsToBothKindsOfMapCopy() {
        Map<Object, Object> target = new LinkedHashMap<>();
        target.put("keep", "原值");
        target.put("add", null);
        Map<Object, Object> input = new LinkedHashMap<>();
        input.put("keep", "新值");
        input.put("add", "补入值");
        input.put("excluded", "跳过");
        input.put("empty", null);
        input.put(1, "数字键");
        CopyOptions options = new CopyOptions(true, false, Set.of("excluded", "rank"));

        BeanUtil.copyProperties(input, target, options);
        TestBean source = new TestBean();
        source.note = "备注";
        BeanUtil.copyProperties(source, target, options);

        assertThat(target).containsExactlyInAnyOrderEntriesOf(
                Map.of("keep", "原值", "add", "补入值", 1, "数字键", "note", "备注"));
    }

    /**
     * 验证失败时异常能定位具体属性，并保留类型转换的原始原因。
     */
    @Test
    void copyFailureReportsThePropertyAndConversionError() {
        TestBean target = new TestBean();
        assertThatThrownBy(() -> BeanUtil.copyProperties(Map.of("score", "无法转为数字"), target, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("score")
                .hasCauseInstanceOf(NumberFormatException.class);
    }

    /**
     * 模拟将 DDL 注解映射为元数据对象，验证显式列名和带 is 前缀的主键属性可通过链式 setter 写入。
     */
    @Test
    void mapsAnnotationAttributesToChainedSetters() {
        ColumnMetadata column = BeanUtil.mapToBean(
                Map.of("name", "start_at", "isPrimary", true),
                ColumnMetadata.class,
                CopyOptions.DEFAULT
        );

        assertThat(column.getName()).isEqualTo("start_at");
        assertThat(column.isPrimary()).isTrue();
        BeanUtil.setProperty(column, "primary", false);
        assertThat(column.isPrimary()).isFalse();
    }

    /**
     * 模拟由 Lombok 生成链式 setter 的元数据对象。
     */
    private static final class ColumnMetadata {
        private String name;
        private boolean primary;

        /**
         * 返回显式列名。
         *
         * @return 未设置时返回 null
         */
        public String getName() {
            return name;
        }

        /**
         * 设置显式列名。
         *
         * @param name 列名
         * @return 当前对象
         */
        public ColumnMetadata setName(String name) {
            this.name = name;
            return this;
        }

        /**
         * 查询该列是否属于主键。
         *
         * @return 属于主键时返回 true
         */
        public boolean isPrimary() {
            return primary;
        }

        /**
         * 设置主键标记。
         *
         * @param primary 该列是否属于主键
         * @return 当前对象
         */
        public ColumnMetadata setPrimary(boolean primary) {
            this.primary = primary;
            return this;
        }
    }

    /**
     * 提供可公开读写的属性、基本类型属性和只写属性，覆盖拷贝时的不同访问限制。
     */
    private static final class TestBean {
        public String displayName;
        public String auditUser;
        public String note;
        public Integer score;
        public int rank;
        private String writeOnly;

        /**
         * 设置只有写入方法的字段，用于验证未允许覆盖时的行为。
         *
         * @param value 新值，可为空
         */
        public void setWriteOnly(String value) {
            writeOnly = value;
        }
    }
}
