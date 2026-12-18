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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.Lists;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.RandomAccess;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证替换 Guava Lists 导入后的调用方式，以及常用视图的读写、边界和源数据关联行为。
 */
class ListsCompatibilityTest {
    /**
     * 验证各工厂的具体返回类型、顺序和可修改性，确保迭代器的旧入口仍处理空引用。
     */
    @Test
    void createsMutableListsFromAllInputForms() {
        ArrayList<Number> empty = Lists.newArrayList();
        ArrayList<Number> fromVarargs = Lists.newArrayList(1, null, 2.5);
        List<Integer> original = new ArrayList<>(List.of(1, 2));
        Iterable<Integer> iterable = original::iterator;
        ArrayList<Number> fromCollection = Lists.newArrayList(original);
        ArrayList<Number> fromIterable = Lists.newArrayList(iterable);
        ArrayList<Number> fromIterator = Lists.newArrayList(original.iterator());
        LinkedList<Number> linked = Lists.newLinkedList(iterable);
        CopyOnWriteArrayList<Number> copyOnWrite = Lists.newCopyOnWriteArrayList(iterable);
        empty.add(1);
        original.add(3);

        assertThat(empty).containsExactly(1);
        assertThat(fromVarargs).containsExactly(1, null, 2.5);
        assertThat(fromCollection).containsExactly(1, 2);
        assertThat(fromIterable).containsExactly(1, 2);
        assertThat(fromIterator).containsExactly(1, 2);
        assertThat(linked).containsExactly(1, 2);
        assertThat(copyOnWrite).containsExactly(1, 2);
        assertThat(Lists.newLinkedList()).isEmpty();
        assertThat(Lists.newCopyOnWriteArrayList()).isEmpty();
        assertThat(Lists.newArrayListWithCapacity(2)).isEmpty();
        assertThat(Lists.newArrayListWithExpectedSize(2)).isEmpty();
        assertThat(ListTs.newArrayList((Iterator<Integer>) null)).isEmpty();
        assertThatThrownBy(() -> Lists.newArrayList((Iterator<Integer>) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Lists.newArrayListWithCapacity(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Lists.newArrayListWithExpectedSize(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证头部参数与尾数组组成只读视图，同时验证原工具类的可变参数仍复制数据和保留空元素。
     */
    @Test
    void exposesPrefixedArrayViewsAndPreservesLegacyCopies() {
        String[] rest = {"b", null};
        List<String> one = Lists.asList("a", rest);
        List<String> two = Lists.asList(null, "a", rest);
        List<String> originalCopy = ListTs.asList(rest);
        List<String> nullableArguments = ListTs.asList("head", null);
        rest[0] = "updated";

        assertThat(one).isInstanceOf(RandomAccess.class).containsExactly("a", "updated", null);
        assertThat(two).containsExactly(null, "a", "updated", null);
        assertThat(originalCopy).containsExactly("b", null);
        assertThat(nullableArguments).containsExactly("head", null);
        assertThatThrownBy(() -> one.set(1, "blocked")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> Lists.asList("a", (String[]) null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * 验证分组外层跟随结构变化，子组委托给源列表，旧分组入口仍接受零长度。
     */
    @Test
    void partitionsUsingCurrentSourceSize() {
        List<Integer> source = new ArrayList<>(List.of(1, 2, 3));
        List<List<Integer>> groups = Lists.partition(source, 2);
        source.addAll(List.of(4, 5));

        assertThat(groups).isInstanceOf(RandomAccess.class)
                .containsExactly(List.of(1, 2), List.of(3, 4), List.of(5));
        groups.get(1).remove(0);
        assertThat(groups).containsExactly(List.of(1, 2), List.of(4, 5));
        groups.get(0).set(1, 8);
        assertThat(source).containsExactly(1, 8, 4, 5);
        assertThatThrownBy(() -> groups.remove(0)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> Lists.partition(source, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Lists.partition(null, 2)).isInstanceOf(NullPointerException.class);
        assertThat(ListTs.partition(source, 0).get(0)).isSameAs(source);
    }

    /**
     * 验证倒序迭代器能够双向移动，且修改操作作用于源列表的对应位置。
     */
    @Test
    void reversesLinkedListsAndPreservesIteratorMutationRules() {
        List<String> source = Lists.newLinkedList(List.of("a", "b", "c", "d"));
        List<String> reversed = ListTs.reverse(source);
        ListIterator<String> iterator = reversed.listIterator(1);

        assertThat(reversed).isNotInstanceOf(RandomAccess.class).containsExactly("d", "c", "b", "a");
        assertThat(Lists.reverse(reversed)).isSameAs(source);
        assertThat(Lists.reverse(new ArrayList<>(source))).isInstanceOf(RandomAccess.class);
        assertThat(iterator.next()).isEqualTo("c");
        iterator.set("C");
        iterator.add("x");
        assertThat(iterator.nextIndex()).isEqualTo(3);
        assertThat(iterator.previousIndex()).isEqualTo(2);
        assertThatThrownBy(iterator::remove).isInstanceOf(IllegalStateException.class);
        assertThat(iterator.previous()).isEqualTo("x");
        iterator.remove();
        assertThat(source).containsExactly("a", "b", "C", "d");
        assertThat(iterator.next()).isEqualTo("b");
        reversed.subList(1, 3).clear();
        assertThat(source).containsExactly("a", "d");
    }

    /**
     * 验证转换只发生在访问时，原列表的修改可见，转换列表支持删除。
     */
    @Test
    void transformsLazilyAndDelegatesRemovalToSource() {
        List<String> source = new LinkedList<>(List.of("aa", "bbb", "c"));
        AtomicInteger conversions = new AtomicInteger();
        List<Integer> transformed = Lists.transform(source, value -> {
            conversions.incrementAndGet();
            return value.length();
        });

        assertThat(transformed).hasSize(3).isNotInstanceOf(RandomAccess.class);
        assertThat(conversions.get()).isZero();
        source.set(0, "first");
        assertThat(transformed.get(0)).isEqualTo(5);
        assertThat(conversions.get()).isOne();
        ListIterator<Integer> iterator = transformed.listIterator(1);
        assertThat(iterator.next()).isEqualTo(3);
        assertThatThrownBy(() -> iterator.set(9)).isInstanceOf(UnsupportedOperationException.class);
        iterator.remove();
        assertThat(source).containsExactly("first", "c");
        assertThat(transformed.removeIf(length -> length == 1)).isTrue();
        assertThat(source).containsExactly("first");
        assertThat(Lists.transform(new ArrayList<>(source), String::length)).isInstanceOf(RandomAccess.class);
    }

    /**
     * 验证字符列表以 UTF-16 码元访问，并跟随可变字符序列的修改。
     */
    @Test
    void exposesUtf16Characters() {
        List<Character> characters = Lists.charactersOf("a\uD83D\uDE00a");
        assertThat(characters).isInstanceOf(RandomAccess.class)
                .containsExactly('a', '\uD83D', '\uDE00', 'a');
        assertThat(characters.lastIndexOf('a')).isEqualTo(3);
        assertThatThrownBy(() -> characters.set(0, 'b')).isInstanceOf(UnsupportedOperationException.class);
        StringBuilder text = new StringBuilder("ab");
        List<Character> view = Lists.charactersOf(text);
        text.setCharAt(1, 'c');
        text.append('d');
        assertThat(view).containsExactly('a', 'c', 'd');
        assertThatThrownBy(() -> view.remove(0)).isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * 验证笛卡尔积的顺序、快照和下标查找，并以过大的组合数验证溢出处理。
     */
    @Test
    void keepsCartesianProductLazyAndValidatesCardinality() {
        List<String> values = new ArrayList<>(List.of("a", "b", "a"));
        List<List<String>> combinations = Lists.cartesianProduct(List.of(values, List.of("1", "2")));
        values.clear();
        assertThat(combinations).containsExactly(
                List.of("a", "1"), List.of("a", "2"), List.of("b", "1"),
                List.of("b", "2"), List.of("a", "1"), List.of("a", "2"));
        assertThat(combinations.indexOf(List.of("a", "2"))).isEqualTo(1);
        assertThat(combinations.lastIndexOf(List.of("a", "2"))).isEqualTo(5);
        assertThat(combinations.contains(Arrays.asList("a", null))).isFalse();
        assertThatThrownBy(() -> combinations.get(0).add("3")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(Lists.cartesianProduct()).containsExactly(List.of());
        assertThat(Lists.cartesianProduct(List.of("a"), List.of())).isEmpty();

        List<Integer> axis = Collections.nCopies(40_000, 8);
        List<List<Integer>> large = Lists.cartesianProduct(axis, axis);
        assertThat(large.size()).isEqualTo(1_600_000_000);
        assertThat(large.get(large.size() - 1)).containsExactly(8, 8);
        assertThat(large.lastIndexOf(List.of(8, 8))).isEqualTo(large.size() - 1);
        List<Integer> overflowing = Collections.nCopies(50_000, 8);
        assertThatThrownBy(() -> Lists.cartesianProduct(overflowing, overflowing))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
