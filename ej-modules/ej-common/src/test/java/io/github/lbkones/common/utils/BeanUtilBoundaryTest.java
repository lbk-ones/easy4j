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
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.TypeReference;
import org.junit.jupiter.api.Test;

import java.beans.Transient;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过公开入口覆盖 Bean、Record、映射和泛型字段的边界，验证异常策略与属性选择的一致性。
 */
class BeanUtilBoundaryTest {

    /**
     * 数据库列名可映射到 Record 组件，排除字段和无效列分别使用组件的 Java 默认值。
     */
    @Test
    void mapsRecordComponentsUsingConfiguredNamesAndExclusions() {
        CopyOptions options = new CopyOptions(true, true, Set.of("updatedBy"), true, true);
        Snapshot snapshot = BeanUtil.mapToBean(
                Map.of("CUSTOMER_ID", "42", "UPDATED_BY", "audit", "QUANTITY", "invalid"),
                Snapshot.class,
                options
        );

        assertThat(snapshot).isEqualTo(new Snapshot(42L, null, 0));
        assertThat(BeanUtil.mapToBeanIgnoreCase(Map.of("CUSTOMER_ID", "7"), Snapshot.class, false))
                .isEqualTo(new Snapshot(7L, null, 0));
        assertThat(BeanUtil.toBeanIgnoreError(Map.of("customerId", "invalid", "quantity", "2"), Snapshot.class))
                .isEqualTo(new Snapshot(0L, null, 2));
    }

    /**
     * Record 批量映射应带着实体值调用规范构造器，允许配置控制每条记录的属性。
     */
    @Test
    void copiesListsOfRecordsWithValidatedConstructorsInOrder() {
        List<Map<String, String>> source = List.of(
                Map.of("name", "第一条", "description", "甲"),
                Map.of("name", "第二条", "description", "乙")
        );
        assertThat(BeanUtil.copyList(source, RequiredName.class))
                .containsExactly(new RequiredName("第一条", "甲"), new RequiredName("第二条", "乙"));
        assertThat(BeanUtil.copyToList(source, RequiredName.class, new CopyOptions(false, true, Set.of("description"))))
                .containsExactly(new RequiredName("第一条", null), new RequiredName("第二条", null));
    }

    /**
     * 确认缺失和空值使用 Java 默认值，并保留构造器拒绝非法记录的异常原因。
     */
    @Test
    void keepsRecordDefaultsAndReportsConstructorFailures() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("customerId", null);
        source.put("updatedBy", null);
        assertThat(BeanUtil.toBean(source, Snapshot.class)).isEqualTo(new Snapshot(0L, null, 0));
        assertThatThrownBy(() -> BeanUtil.toBeanIgnoreError(Map.of("description", "无名称"), RequiredName.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RequiredName")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    /**
     * 同时存在显式组件名和下划线列名时，Record 优先使用显式值，与映射的遍历次序无关。
     */
    @Test
    void prioritizesExactRecordComponentNameIncludingAnExplicitNull() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("customer_id", "18");
        source.put("customerId", null);
        assertThat(BeanUtil.toBean(source, Snapshot.class).customerId()).isZero();
        source.clear();
        source.put("customerId", "12");
        source.put("customer_id", "18");
        assertThat(BeanUtil.toBean(source, Snapshot.class).customerId()).isEqualTo(12);
    }

    /**
     * 严格转换 Record 时，失败信息应能定位到组件，并保留底层转换异常。
     */
    @Test
    void reportsWhichRecordComponentCannotBeConverted() {
        assertThatThrownBy(() -> BeanUtil.toBean(Map.of("quantity", "invalid"), Snapshot.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quantity")
                .hasCauseInstanceOf(NumberFormatException.class);
    }

    /**
     * 复制 Record 数据应读取规范组件，即使存在同名的计算型 JavaBean getter。
     */
    @Test
    void usesRecordComponentAccessorAheadOfJavaBeanGetter() {
        Label value = new Label("原始值");

        assertThat(BeanUtil.beanToMap(value)).containsExactlyEntriesOf(Map.of("name", "原始值"));
        assertThat(BeanUtil.<String>getProperty(value, "name")).isEqualTo("原始值");
        assertThat(BeanUtil.copyProperties(value, Label.class)).isEqualTo(value);
    }

    /**
     * 只读取参与构造的属性，并在宽松模式下略过匹配到的故障 getter。
     */
    @Test
    void avoidsUnmatchedGettersAndSkipsFailedRecordReadsInLenientMode() {
        ReadFailure source = new ReadFailure();
        assertThat(BeanUtil.toBean(source, RequiredName.class)).isEqualTo(new RequiredName("可读", null));
        assertThat(BeanUtil.toBeanIgnoreError(source, LabelAndScore.class))
                .isEqualTo(new LabelAndScore("可读", null));
        assertThatThrownBy(() -> BeanUtil.toBean(source, LabelAndScore.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("score")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    /**
     * DTO 转现有 Bean 时，宽松模式可以跨过故障 getter 并继续填充正常属性。
     */
    @Test
    void continuesAfterSourceGetterFailureWhenCopyingToABean() {
        Editable target = new Editable();
        target.score = 7;

        BeanUtil.copyProperties(new ReadFailure(), target, new CopyOptions(false, true, Set.of(), false, true));

        assertThat(target.name).isEqualTo("可读");
        assertThat(target.score).isEqualTo(7);
        assertThatThrownBy(() -> BeanUtil.copyProperties(new ReadFailure(), new Editable()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("score")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    /**
     * 导出映射时不可读取的属性应被省略，已存在的值应保留。
     */
    @Test
    void continuesAfterSourceGetterFailureWhenCopyingToAMap() {
        Map<String, Object> target = new LinkedHashMap<>(Map.of("score", 7));

        BeanUtil.copyProperties(new ReadFailure(), target, new CopyOptions(false, true, Set.of(), false, true));

        assertThat(target).hasSize(3).containsEntry("score", 7).containsEntry("name", "可读").containsEntry("note", null);
    }

    /**
     * 禁止覆盖时，目标 getter 抛出异常应跳过该属性，仍可填充其他可确认的空值。
     */
    @Test
    void skipsUnreadableTargetPropertyWithoutOverwritingIt() {
        ReadFailure target = new ReadFailure();
        BeanUtil.copyProperties(
                Map.of("score", "9", "note", "继续填充"),
                target,
                new CopyOptions(false, false, Set.of(), false, true)
        );

        assertThat(target.storedScore).isEqualTo(7);
        assertThat(target.note).isEqualTo("继续填充");
    }

    /**
     * 转换抛出非 IllegalArgumentException 的运行时异常时，严格模式报告属性，宽松模式继续。
     */
    @Test
    void handlesRuntimeConversionFailuresWithTheSameErrorPolicy() {
        Map<String, Object> source = Map.of("flag", new byte[0], "name", "已填充");
        Editable target = BeanUtil.toBeanIgnoreError(source, Editable.class);
        assertThat(target.flag).isEqualTo((byte) 4);
        assertThat(target.name).isEqualTo("已填充");

        assertThatThrownBy(() -> BeanUtil.toBean(source, Editable.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("flag")
                .hasCauseInstanceOf(IndexOutOfBoundsException.class);
    }

    /**
     * 校验 setter 拒绝非法值时，严格模式报告原始错误，宽松模式保留原值。
     */
    @Test
    void isolatesExceptionsThrownBySetter() {
        ReadFailure target = new ReadFailure();
        Map<String, Object> source = Map.of("score", -1, "note", "已填充");
        assertThat(BeanUtil.fillBeanWithMap(source, target, true)).isSameAs(target);
        assertThat(target.storedScore).isEqualTo(7);
        assertThat(target.note).isEqualTo("已填充");
        assertThatThrownBy(() -> BeanUtil.fillBeanWithMap(source, target, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("score")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    /**
     * 子类已绑定的泛型字段和 setter 应执行正确的元素转换，避免业务读取时发生类型转换异常。
     */
    @Test
    void resolvesInheritedGenericFieldsAndSettersForConcreteBeans() {
        LongPayload target = new LongPayload();
        BeanUtil.copyProperties(Map.of("items", List.of("2", "3")), target);
        BeanUtil.setProperty(target, "value", "4");

        assertThat(target.items).containsExactly(2L, 3L);
        assertThat(target.getValue()).isEqualTo(4L);
        assertThat(BeanUtil.mapToBean(Map.of("items", List.of("5")), LongPayload.class, false).items)
                .containsExactly(5L);
    }

    /**
     * 显式的参数化类型继续参与 Bean 及 Record 的泛型容器转换。
     */
    @Test
    void retainsExplicitGenericConversionForBeansAndRecords() {
        GenericPayload<Long> bean = Convert.convert(
                new TypeReference<GenericPayload<Long>>() { }, Map.of("items", List.of("6"), "value", "7")
        );
        GenericSnapshot<Long> record = Convert.convert(
                new TypeReference<GenericSnapshot<Long>>() { }, Map.of("items", List.of("8"))
        );

        assertThat(bean.items).containsExactly(6L);
        assertThat(bean.getValue()).isEqualTo(7L);
        assertThat(record.items()).containsExactly(8L);
    }

    /**
     * 没有明确属性路径时应返回空值，避免返回整个源实例或误读映射的空键。
     */
    @Test
    void returnsNullForMissingNestedPathsAndMissingSegments() {
        assertThat(BeanUtil.<Object>getProperty(Map.of("name", "一"), null)).isNull();
        assertThat(BeanUtil.<Object>getProperty(new Label("一"), null)).isNull();
        assertThat(BeanUtil.<Object>getProperty(Map.of("", "空键"), "")).isNull();
        assertThat(BeanUtil.<Object>getProperty(Map.of("item", Map.of("", "空键")), "item.")).isNull();
        assertThat(BeanUtil.<Object>getProperty(Map.of("item", Map.of("name", "一")), "item..name")).isNull();
        assertThat(BeanUtil.<Object>getProperty(null, "item.name")).isNull();
    }

    /**
     * 点路径支持 Bean 和映射交替嵌套，每层映射中的精确键优先于继续拆分。
     */
    @Test
    void honorsExactDottedKeysAtEachMapLevelIncludingNullValues() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("meta.name", "精确键");
        item.put("meta", new Label("嵌套值"));
        Map<String, Object> source = Map.of("item", item);

        assertThat(BeanUtil.<String>getProperty(source, "item.meta.name")).isEqualTo("精确键");
        item.put("meta.name", null);
        assertThat(BeanUtil.<Object>getProperty(source, "item.meta.name")).isNull();
        item.remove("meta.name");
        assertThat(BeanUtil.<String>getProperty(source, "item.meta.name")).isEqualTo("嵌套值");
        assertThat(BeanUtil.<String>getProperty(Map.of("item.meta.name", "顶层键", "item", item), "item.meta.name"))
                .isEqualTo("顶层键");
    }

    /**
     * 可选的映射投影入口接受空源，且保留已提供的目标映射和现有条目。
     */
    @Test
    void handlesNullSourcesForConfiguredBeanToMapOverloads() {
        assertThat(BeanUtil.beanToMap(null, true, true)).isEmpty();
        Map<String, Object> target = new LinkedHashMap<>(Map.of("keep", true));
        assertThat(BeanUtil.beanToMap(null, target, false, false)).isSameAs(target);
        assertThat(target).containsExactlyEntriesOf(Map.of("keep", true));
        assertThatThrownBy(() -> BeanUtil.beanToMap(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * 拷贝使用 getter 和公开实例字段，跳过静态、瞬态与只读字段的写入。
     */
    @Test
    void mapsReadableFieldsWithoutWritingStaticTransientOrFinalState() {
        AccessFlags target = BeanUtil.toBean(
                Map.of("name", "映射值", "temporary", "其他", "constant", "其他", "STATIC_VALUE", "其他"),
                AccessFlags.class
        );

        assertThat(BeanUtil.beanToMap(target, true, true))
                .containsExactlyInAnyOrderEntriesOf(Map.of("name", "映射值", "constant", "只读"));
        assertThat(target.temporary).isEqualTo("瞬态");
        assertThat(AccessFlags.STATIC_VALUE).isEqualTo("静态");
        assertThat(BeanUtil.hasPublicField(AccessFlags.class)).isTrue();
        assertThat(BeanUtil.hasGetter(AccessFlags.class)).isFalse();
        assertThat(BeanUtil.isBean(AccessFlags.class)).isTrue();
        assertThat(BeanUtil.isReadableBean(AccessFlags.class)).isTrue();
        assertThat(BeanUtil.isBean(null)).isFalse();
    }

    /**
     * 只读字段及瞬态字段不能作为 Bean 的写入入口，公开字段检测仍可识别这些实例字段。
     */
    @Test
    void distinguishesReadableFieldsFromWritableBeanTargets() {
        assertThat(BeanUtil.hasPublicField(ReadOnlyFields.class)).isTrue();
        assertThat(BeanUtil.isReadableBean(ReadOnlyFields.class)).isTrue();
        assertThat(BeanUtil.isBean(ReadOnlyFields.class)).isFalse();
        assertThat(BeanUtil.isBean(Snapshot.class)).isFalse();
        assertThat(BeanUtil.isBean(ReadFailure.class)).isTrue();
    }

    /**
     * 普通 Bean 批量复制保留顺序，源空元素创建独立的默认目标实例。
     */
    @Test
    void copiesNullListElementsToIndependentDefaultBeans() {
        List<Editable> result = BeanUtil.copyList(Arrays.asList(Map.of("name", "已填充"), null, null), Editable.class);
        assertThat(result).extracting(bean -> bean.name).containsExactly("已填充", null, null);
        assertThat(result.get(1)).isNotSameAs(result.get(2));
        assertThat(BeanUtil.copyToList(null, Editable.class, new CopyOptions(true, false, Set.of()))).isEmpty();
        result.remove(0);
        assertThat(result).hasSize(2);
    }

    /**
     * 构造器工厂的可重复调用返回独立对象，并沿用基本类型和容器的默认规则。
     */
    @Test
    void createsFreshDefaultsForTypesWithDifferentConstructionRules() {
        var factory = BeanUtil.instanceFactory(Editable.class);
        assertThat(factory.get()).isNotSameAs(factory.get());
        assertThat(BeanUtil.newNoArgInstance(Editable.class).flag).isEqualTo((byte) 4);
        assertThat(BeanUtil.instanceFactory(int.class).get()).isZero();
        assertThat(BeanUtil.instanceFactory(String[].class).get()).isEmpty();
        Set<?> emptySet = BeanUtil.instanceFactory(Set.class).get();
        assertThat(emptySet).isEmpty();
        assertThatThrownBy(() -> BeanUtil.newNoArgInstance(RequiredName.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(NoSuchMethodException.class);
    }

    /**
     * 目标映射按访问排序时，自我复制及从自身只读视图复制不会中断或丢失数据。
     */
    @Test
    void copiesMapsThatShareEntriesWithoutConcurrentModification() {
        Map<String, Object> target = new LinkedHashMap<>(8, 0.75F, true);
        target.put("first", 1);
        target.put("second", 2);

        BeanUtil.copyProperties(target, target);
        Map<String, Object> sourceView = Collections.unmodifiableMap(target);
        BeanUtil.copyProperties(sourceView, target);
        BeanUtil.copyProperties(sourceView, target, new CopyOptions(false, false, Set.of()));
        assertThat(target).containsExactlyInAnyOrderEntriesOf(Map.of("first", 1, "second", 2));
    }

    /**
     * 经过拷贝配置筛选后，目标仍可按 Map 的身份键规则保留内容相等的不同键。
     */
    @Test
    void preservesIdentityMapKeysWhenFilteringEntries() {
        String first = new String("same");
        String second = new String("same");
        Map<Object, Object> source = new IdentityHashMap<>();
        source.put(first, 1);
        source.put(second, 2);
        source.put(null, 3);
        source.put("empty", null);
        Map<Object, Object> target = new IdentityHashMap<>();

        BeanUtil.copyProperties(source, target, new CopyOptions(true, true, Set.of()));

        assertThat(target).hasSize(3);
        assertThat(target.get(first)).isEqualTo(1);
        assertThat(target.get(second)).isEqualTo(2);
        assertThat(target.get(null)).isEqualTo(3);
    }

    /**
     * 模拟从数据库行映射得到的订单快照。
     *
     * @param customerId 客户标识，缺省为零
     * @param updatedBy 操作人，可为空
     * @param quantity 数量，缺省为零
     */
    private record Snapshot(long customerId, String updatedBy, int quantity) {
    }

    /**
     * 用必填组件校验验证 Record 的规范构造路径。
     *
     * @param name 必填名称
     * @param description 可空备注
     */
    private record RequiredName(String name, String description) {
        /**
         * 构造需要有效业务名称的快照。
         *
         * @param name 必填名称
         * @param description 可空备注
         * @throws IllegalStateException 名称未提供时抛出
         */
        private RequiredName {
            if (name == null) {
                throw new IllegalStateException("名称必填");
            }
        }
    }

    /**
     * 保存名称并提供一个不用于序列化的展示 getter。
     *
     * @param name 原始名称
     */
    private record Label(String name) {
        /**
         * 生成前端展示值。
         *
         * @return 带前缀的展示名称
         */
        public String getName() {
            return "展示：" + name;
        }
    }

    /**
     * 接收一个可选分值，用于验证故障 getter 的跳过策略。
     *
     * @param name 名称
     * @param score 分值，可为空
     */
    private record LabelAndScore(String name, Integer score) {
    }

    /**
     * 提供部分可读写属性，模拟延迟 getter 失败和 setter 校验失败。
     */
    private static final class ReadFailure {
        private int storedScore = 7;
        public String note;

        /**
         * 读取正常加载的静态业务名称。
         *
         * @return 可用的名称
         */
        public String getName() {
            return "可读";
        }

        /**
         * 模拟尚未成功加载的属性。
         *
         * @return 属性值
         * @throws IllegalStateException 分值未加载时抛出
         */
        public Integer getScore() {
            throw new IllegalStateException("读取分值失败");
        }

        /**
         * 更新存储的分值并校验非负约束。
         *
         * @param score 待保存的非空整数分值
         * @throws IllegalStateException 分值为负时抛出
         */
        public void setScore(Integer score) {
            if (score < 0) {
                throw new IllegalStateException("分值必须非负");
            }
            storedScore = score;
        }
    }

    /**
     * 提供可直接修改的字段，便于检查失败属性和成功属性分别如何落值。
     */
    private static final class Editable {
        public String name;
        public Integer score;
        public byte flag = 4;
    }

    /**
     * 用于核对不同访问标志的读取和写入范围。
     */
    private static final class AccessFlags {
        public static final String STATIC_VALUE = "静态";
        public final String constant = "只读";
        public transient String temporary = "瞬态";
        public String name;

        /**
         * 提供一个标注为瞬态的计算属性。
         *
         * @return 只供计算使用的临时值
         */
        @Transient
        public String getComputed() {
            return "计算值";
        }
    }

    /**
     * 提供公开但无法通过 BeanUtil 写入的字段。
     */
    private static final class ReadOnlyFields {
        public final String name = "只读";
        public transient String note;
    }

    /**
     * 使用同一类型变量声明公开列表字段及 Bean 访问器。
     *
     * @param <T> 属性和列表元素的目标类型
     */
    private static class GenericPayload<T> {
        public List<T> items;
        private T value;

        /**
         * 读取当前保存的值。
         *
         * @return 未填充时返回 null
         */
        public T getValue() {
            return value;
        }

        /**
         * 写入按目标类型转换后的值。
         *
         * @param value 转换后的值，可为空
         */
        public void setValue(T value) {
            this.value = value;
        }
    }

    /**
     * 将继承属性的类型变量固定为 Long，模拟应用中的具体 DTO。
     */
    private static final class LongPayload extends GenericPayload<Long> {
    }

    /**
     * 验证 Convert 能把显式指定的类型参数传入 Record 组件映射。
     *
     * @param items 元素值
     * @param <T> 元素类型
     */
    private record GenericSnapshot<T>(List<T> items) {
    }
}
