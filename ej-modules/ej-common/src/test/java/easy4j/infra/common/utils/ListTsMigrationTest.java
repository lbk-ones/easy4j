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
package easy4j.infra.common.utils;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.bean.TypeUtil;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过公开入口验证迁移后的集合行为，以及旧包名的加载和调用。
 */
class ListTsMigrationTest {

    /**
     * 工具类和旧包名入口均应由 ej-pure 提供，旧类仍保留公开构造器。
     */
    @Test
    void oldPackageResolvesToThePureImplementation() {
        Class<?> oldType = easy4j.infra.common.utils.ListTs.class;
        assertThat(oldType.getProtectionDomain().getCodeSource().getLocation())
                .isEqualTo(ListTs.class.getProtectionDomain().getCodeSource().getLocation());
        assertThat(new easy4j.infra.common.utils.ListTs()).isInstanceOf(ListTs.class);
        assertThat(easy4j.infra.common.utils.ListTs.splitToList("a|b", "|")).containsExactly("a", "b");
    }

    /**
     * 用只能计算一次的键验证分组和两类映射，覆盖重复键、空键及首个空值。
     */
    @Test
    void groupingAndMappingEvaluateTheKeyOnce() {
        List<String> source = List.of("a-first", "a-later", "b-first", "skip");
        AtomicInteger calls = new AtomicInteger();
        Function<String, String> keyMapper = value -> {
            calls.incrementAndGet();
            return value.equals("skip") ? null : value.substring(0, 1);
        };

        assertThat(ListTs.groupBy(source, keyMapper)).containsExactlyInAnyOrderEntriesOf(
                Map.of("a", List.of("a-first", "a-later"), "b", List.of("b-first")));
        assertThat(calls.getAndSet(0)).isEqualTo(source.size());

        assertThat(ListTs.mapOne(source, keyMapper)).containsExactlyInAnyOrderEntriesOf(
                Map.of("a", "a-first", "b", "b-first"));
        assertThat(calls.getAndSet(0)).isEqualTo(source.size());

        Map<String, String> mapped = ListTs.toMap(
                source, keyMapper, value -> value.equals("a-first") ? null : value);
        assertThat(mapped).hasSize(2).containsEntry("a", null).containsEntry("b", "b-first");
        assertThat(calls.get()).isEqualTo(source.size());
        assertThat(ListTs.groupByStrKey(Arrays.asList(null, "-", "a"), Function.identity()))
                .containsEntry("-", Arrays.asList(null, "-"));
    }

    /**
     * 原拆分算法会把四个元素分为两份，验证现在能准确返回三份，且各份独立于源链表。
     */
    @Test
    void splitCollectionReturnsTheRequestedNumberOfBalancedGroups() {
        List<Integer> source = new LinkedList<>(List.of(1, 2, 3, 4));
        List<List<Integer>> parts = ListTs.splitCollection(source, 3);

        assertThat(parts).containsExactly(List.of(1, 2), List.of(3), List.of(4));
        parts.get(0).set(0, 9);
        assertThat(source).containsExactly(1, 2, 3, 4);
        assertThat(ListTs.splitCollection(source, Integer.MAX_VALUE))
                .containsExactly(List.of(1), List.of(2), List.of(3), List.of(4));
        assertThat(ListTs.splitCollection(null, 0)).isEmpty();
        assertThatThrownBy(() -> ListTs.splitCollection(source, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 固定长度分组仍返回视图，批量均分和固定长度拆分具有不同的引用语义。
     */
    @Test
    void partitionKeepsViewsAndHandlesTheRemainder() {
        List<Integer> source = new ArrayList<>(List.of(1, 2, 3));
        List<List<Integer>> groups = ListTs.partition(source, 2);

        assertThat(groups).containsExactly(List.of(1, 2), List.of(3));
        groups.get(0).set(0, 9);
        assertThat(source).containsExactly(9, 2, 3);
        assertThat(ListTs.partition(source, 0).get(0)).isSameAs(source);
    }

    /**
     * 使用有固定遍历顺序的非列表集合验证按位置读取、分组和拆分。
     * 同时验证拆分产物可修改且独立于源集合，旧包的列表入口仍可直接调用。
     */
    @Test
    void acceptsNonListCollectionsForOrderingAndLookup() {
        Collection<String> source = new LinkedHashSet<>(Arrays.asList("a", null, "b", "c"));

        assertThat(ListTs.get(source, 2, "missing")).isEqualTo("b");
        assertThat(ListTs.get(source, 1, "missing")).isNull();
        assertThat(ListTs.get(source, 4, "missing")).isEqualTo("missing");
        assertThat(ListTs.getOrDefault(source, 1, String.class)).isNull();
        assertThat(ListTs.getOrDefault(source, 4, String.class)).isEmpty();
        assertThat(ListTs.groupBy(source, value -> value == null ? null : value.length()))
                .containsEntry(1, List.of("a", "b", "c"));

        List<List<String>> groups = ListTs.partition(source, 2);
        assertThat(groups).containsExactly(Arrays.asList("a", null), List.of("b", "c"));
        groups.get(0).set(0, "updated");
        assertThat(source).containsExactly("a", null, "b", "c");
        assertThat(easy4j.infra.common.utils.ListTs.partition(List.of("a", "b"), 1))
                .containsExactly(List.of("a"), List.of("b"));
    }

    /**
     * 验证映射、类型筛选和遍历支持非列表集合，且集合可作为展开结果的写入目标。
     */
    @Test
    void mapsTraversesAndWritesNonListCollections() {
        Collection<Integer> numbers = new LinkedHashSet<>(List.of(1, 2, 3));
        assertThat(ListTs.filter(numbers, value -> value > 1)).containsExactly(2, 3);
        assertThat(ListTs.toMap(numbers, value -> value % 2)).containsEntry(1, 1);
        assertThat(ListTs.distinct(numbers, value -> value % 2)).containsExactly(3, 2);
        assertThat(ListTs.mapStringToList(numbers, String::valueOf)).containsExactly("1", "2", "3");
        assertThat(ListTs.pickByClass(numbers, Integer.class)).containsExactly(1, 2, 3);

        List<Integer> visited = new ArrayList<>();
        Function<Integer, List<Integer>> children = value -> value < 4 ? List.of(4) : List.of();
        ListTs.doLoop(numbers, children, visited::add);
        assertThat(visited).containsExactly(1, 4, 2, 4, 3, 4);
        easy4j.infra.common.utils.ListTs.doLoop(List.of(1), value -> List.of(), visited::add);
        assertThat(visited).endsWith(4, 1);

        Collection<Object> results = new LinkedHashSet<>();
        ListTs.add(results, "existing");
        ListTs.flatten(new Object[]{new Object[]{"a", "existing"}, List.of("b")}, results);
        assertThat(results).containsExactly("existing", "a", "b");
    }

    /**
     * 曾经首个元素为字符串时会忽略取键函数，验证链表也按指定键与稳定顺序去重。
     */
    @Test
    void distinctUsesTheProvidedKeyForStringsAndLinkedLists() {
        List<String> rows = new LinkedList<>(List.of("z-first", "a-first", "z-last", "skip"));
        assertThat(ListTs.distinct(rows, value -> value.equals("skip") ? null : value.charAt(0)))
                .containsExactly("z-last", "a-first");
        assertThat(ListTs.distinct(Arrays.asList("x", null, "x", null), null)).containsExactly("x", null);
    }

    /**
     * 验证超过旧并行阈值时，集合回调仍在调用线程按输入顺序执行。
     */
    @Test
    void largeInputsDoNotRunCallbacksOnTheCommonPool() {
        List<Integer> source = IntStream.range(0, 4_000).boxed().toList();
        Thread caller = Thread.currentThread();
        List<Integer> invoked = new ArrayList<>();

        assertThat(ListTs.asStream(source).isParallel()).isFalse();
        assertThat(ListTs.mapToList(source, value -> {
            assertThat(Thread.currentThread()).isSameAs(caller);
            invoked.add(value);
            return value;
        })).containsExactlyElementsOf(source);
        assertThat(invoked).containsExactlyElementsOf(source);
    }

    /**
     * 验证只提供一次迭代器的输入可读取和追加，并且可以从目标集合的视图复制元素。
     */
    @Test
    void lookupAndAddAllReadIterablesOnlyOnce() {
        AtomicInteger lookupCalls = new AtomicInteger();
        Iterable<String> lookup = () -> lookupCalls.getAndIncrement() == 0
                ? List.of("first", "second").iterator() : List.<String>of().iterator();

        assertThat(ListTs.get(lookup, -1)).isNull();
        assertThat(ListTs.get(lookup, 1)).isEqualTo("second");
        assertThat(lookupCalls.get()).isEqualTo(1);

        List<String> destination = new ArrayList<>(List.of("first"));
        Iterator<String> iterator = Arrays.asList(null, "", "third").iterator();
        AtomicInteger addCalls = new AtomicInteger();
        ListTs.addAll(destination, () -> addCalls.getAndIncrement() == 0
                ? iterator : List.<String>of().iterator());
        assertThat(addCalls.get()).isEqualTo(1);
        ListTs.addAll(destination, destination.subList(0, 1));
        assertThat(destination).containsExactly("first", "", "third", "first");
    }

    /**
     * 当下标有效但列表读取失败时，验证异常不会被误当作下标越界。
     */
    @Test
    void indexedLookupPropagatesUnexpectedListFailures() {
        List<String> source = new AbstractList<>() {
            /**
             * 模拟底层数据源在合法下标上出现读取异常。
             *
             * @param index 从零开始的表下标
             * @return 无法取得元素
             * @throws IllegalStateException 始终抛出，模拟底层读取失败
             */
            @Override
            public String get(int index) {
                throw new IllegalStateException("读取失败");
            }

            /**
             * 声明列表有一个元素，使下标零处于有效范围内。
             *
             * @return 列表长度一
             */
            @Override
            public int size() {
                return 1;
            }
        };
        assertThat(ListTs.get(source, 3, "default")).isEqualTo("default");
        assertThatThrownBy(() -> ListTs.get(source, 0, "default")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ListTs.getOrDefault(source, 0, String.class))
                .isInstanceOf(IllegalStateException.class);
    }

    /**
     * 测试超深树和带回边的树，验证先序顺序及共享节点的重复访问语义。
     */
    @Test
    void treeTraversalSkipsBackEdgesWithoutLosingSharedNodes() {
        List<Integer> visited = new ArrayList<>();
        ListTs.doLoop(
                List.of(0, 2),
                value -> switch (value) {
                    case 0 -> List.of(1, 2);
                    case 1 -> List.of(0, 2);
                    default -> List.of();
                },
                visited::add);
        assertThat(visited).containsExactly(0, 1, 2, 2, 2);

        AtomicInteger depth = new AtomicInteger();
        ListTs.doLoop(List.of(0), value -> value < 20_000 ? List.of(value + 1) : List.of(),
                value -> depth.incrementAndGet());
        assertThat(depth.get()).isEqualTo(20_001);
    }

    /**
     * 测试引用数组有自引用时正常退出，同时保留对可迭代元素只展开一层的约定。
     */
    @Test
    void flattenHandlesCyclesAndPreservesSingleLevelIterableExpansion() {
        List<Object> unexpanded = List.of("inner");
        Object[] root = new Object[3];
        root[0] = "first";
        root[1] = root;
        root[2] = new Object[]{List.of(unexpanded), null};

        List<Object> flattened = new ArrayList<>();
        ListTs.flatten(root, flattened);
        assertThat(flattened).containsExactly("first", unexpanded, null);
    }

    /**
     * 覆盖包含正则元字符的多字符分隔符、起始和中间空段，以及过去会被移除的末尾空段。
     */
    @Test
    void splitUsesLiteralDelimitersAndPreservesTheLegacyTrailingRule() {
        String separator = ".*\\E";
        String input = separator + "a" + separator + separator + "b" + separator;
        assertThat(StrUtil.splitLiteral(input, separator)).containsExactly("", "a", "", "b");
        assertThat(ListTs.split(input, separator)).isEqualTo(StrUtil.splitLiteral(input, separator));
        assertThat(ListTs.splitToList("a", "")).containsExactly("a");
        assertThat(StrUtil.splitLiteralToList(".", ".")).isEmpty();
        assertThat(StrUtil.splitToStr("a.b.", ".", "|")).isEqualTo("a|b");
        assertThat(ListTs.splitToStr("a.b.", ".", "|")).isEqualTo("a|b");
        assertThat(StrUtil.split("a1b23c", "\\d+")).containsExactly("a", "b", "c");
    }

    /**
     * 验证原有广义空值和空白字符规则，以及 Collection 和 Set 重载各自的空值约定。
     */
    @Test
    void emptyValuesAndSpecialBlankCharactersPreserveCompatibility() {
        assertThat(ListTs.asNonNullList(null, "", List.of(), Map.of(), new int[0], false, " "))
                .containsExactly(false, " ");
        assertThat(ListTs.mapStringToList(Arrays.asList(null, "\u00A0\uFEFF", "ok"), Function.identity()))
                .containsExactly("ok");
        Collection<String> values = Arrays.asList(null, "a");
        assertThat(ListTs.join(",", values)).isEqualTo("a");
        assertThat(StrUtil.joinNonNull(",", values)).isEqualTo("a");
        Set<String> set = new LinkedHashSet<>(values);
        assertThat(ListTs.join(",", set)).isEqualTo("null,a");
        assertThat(StrUtil.joinWithNulls(",", set)).isEqualTo("null,a");
        assertThat(StrUtil.join(",", values)).isEqualTo("null,a");
        assertThat(StrUtil.equalIgnoreCase(Arrays.asList(null, "USER"), "user")).isTrue();
        assertThat(ListTs.equalIgnoreCase(Arrays.asList(null, "USER"), null)).isTrue();
    }

    /**
     * 验证字符串工具能直接映射、过滤、去重及生成随机文本，迁移前的入口仍返回同样的结果。
     */
    @Test
    void stringUtilitiesExposeMigratedMappingAndRandomGeneration() {
        List<String> source = Arrays.asList(null, "a", "\u00A0\uFEFF", "a", "b");
        assertThat(StrUtil.mapStringToList(source, Function.identity())).containsExactly("a", "a", "b");
        assertThat(StrUtil.mapStrDistToList(source, Function.identity())).containsExactly("a", "b");
        assertThat(ListTs.mapStrDistToList(source, Function.identity())).containsExactly("a", "b");
        assertThat(StrUtil.tListToListString(source, Function.identity())).containsExactlyElementsOf(source);
        assertThat(ListTs.tListToListString(source, Function.identity())).containsExactlyElementsOf(source);
        assertThat(StrUtil.randomStrList(16)).hasSize(16).allMatch(text -> text.matches("[A-Za-z0-9]"));
        assertThat(ListTs.randomStrList(-1)).isEmpty();
    }

    /**
     * 验证标量、枚举、基本类型数组、映射值以及普通 Bean 都能通过公开转换入口处理。
     */
    @Test
    void convertsCommonJdkTypesAndBeanValues() {
        assertThat(ListTs.objectToListT(new Object[]{"12", true, null}, int.class, null))
                .containsExactly(12, 1, null);
        assertThat(ListTs.objectToListT(List.of("OFF", 1), State.class, null))
                .containsExactly(State.OFF, State.ON);
        LocalDate expectedDate = LocalDate.of(2026, 12, 11);
        assertThat(ListTs.objectToListT(List.of("2026-12-11", "20261211", "2026/12/11"), LocalDate.class, null))
                .containsExactly(expectedDate, expectedDate, expectedDate);
        assertThat(ListTs.objectToListT("--12-11", MonthDay.class, null))
                .containsExactly(MonthDay.of(12, 11));
        assertThat(ListTs.objectToListT(new Date(2_000), Long.class, null)).containsExactly(2_000L);
        assertThat(ListTs.objectToListT(true, Character.class, null)).containsExactly('\1');
        assertThat(ListTs.objectToListT(new StringBuilder("a"), CharSequence.class, null)).containsExactly("a");
        assertThat(ListTs.objectToListT("a,,", List.class, null).get(0)).isEqualTo(List.of("a"));
        assertThat(ListTs.objectToListT(List.of("2,3"), int[].class, null).get(0))
                .containsExactly(2, 3);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("second", 2);
        values.put("first", 1);
        assertThat(ListTs.objectToListT(values, String.class, null)).containsExactly("2", "1");

        Map<String, Object> rawBean = Map.of("display_name", "a", "count", "9", "numbers", List.of("10", "11"));
        assertThat(ListTs.objectToListT(List.of(rawBean), Bean.class, null).get(0))
                .satisfies(bean -> {
                    assertThat(bean.displayName).isEqualTo("a");
                    assertThat(bean.count).isEqualTo(9);
                    assertThat(bean.numbers).containsExactly(10, 11);
                });
        assertThatThrownBy(() -> ListTs.objectToListT("invalid", Integer.class, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证列表拷贝的逐项构造、Bean 属性映射、空元素占位及无参构造失败的异常原因。
     */
    @Test
    void copiesBeanPropertiesAndConstructsDefaults() {
        List<Bean> copies = ListTs.copyList(Arrays.asList(new SourceBean("first", "9"), null), Bean.class);
        assertThat(copies.get(0).displayName).isEqualTo("first");
        assertThat(copies.get(0).count).isEqualTo(9);
        assertThat(copies.get(1)).isNotSameAs(copies.get(0));
        assertThat(copies.get(1).count).isEqualTo(5);

        assertThat(ListTs.getOrDefault(copies, 4, Bean.class).count).isEqualTo(5);
        assertThat(ListTs.getOrDefault(Arrays.asList((Bean) null), 0, Bean.class)).isNull();
        assertThatThrownBy(() -> ListTs.getOrDefault(null, 0, SourceBean.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(NoSuchMethodException.class);
    }

    /**
     * 从工具类所在包以外直接调用 Bean 工具和两种类型转换入口。
     *
     * @throws NoSuchFieldException 测试用 Bean 缺少声明泛型列表的字段时抛出
     */
    @Test
    void exposesBeanAndTypeConversionOperationsOutsideThePurePackage() throws NoSuchFieldException {
        SourceBean source = new SourceBean("direct", "9");
        Map<String, Object> properties = BeanUtil.beanToMap(source);
        assertThat(properties).containsEntry("displayName", "direct").containsEntry("count", "9");
        assertThat(BeanUtil.convertBean(properties, Bean.class).count).isEqualTo(9);
        assertThat(BeanUtil.copyList(Set.of(source), Bean.class).get(0).displayName)
                .isEqualTo("direct");
        assertThat(BeanUtil.copyList(null, Bean.class)).isEmpty();
        assertThat(BeanUtil.newNoArgInstance(Bean.class).count).isEqualTo(5);
        var factory = BeanUtil.instanceFactory(Bean.class);
        assertThat(factory.get()).isNotSameAs(factory.get());

        assertThat(TypeUtil.convert("12", Integer.class)).isEqualTo(12);
        var listType = Bean.class.getField("numbers").getGenericType();
        assertThat(TypeUtil.convert(List.of("2", "3"), listType)).isEqualTo(List.of(2, 3));
    }

    /**
     * 用于验证枚举名称和顺序转换。
     */
    private enum State {
        OFF, ON
    }

    /**
     * 以公开字段和写入方法模拟目标 DTO，验证泛型列表元素转换及基本类型初始值。
     */
    private static final class Bean {
        public String displayName;
        private int count = 5;
        public List<Integer> numbers;

        /**
         * 接收复制后的计数，用于验证转换流程能调用 JavaBean 写入方法。
         *
         * @param count 已转换为整数的计数
         */
        public void setCount(int count) {
            this.count = count;
        }
    }

    /**
     * 以记录类模拟只读属性源及缺失无参构造器的类型。
     *
     * @param displayName 源名称
     * @param count       源计数，使用字符串触发数值转换
     */
    private record SourceBean(String displayName, String count) {
    }
}
