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
import io.github.lbkones.pure.time.DateUtil;
import io.github.lbkones.pure.time.LocalDateTimeUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.collection.Sets;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.tree.Tree;
import io.github.lbkones.pure.tree.TreeNode;
import io.github.lbkones.pure.tree.TreeNodeConfig;
import io.github.lbkones.pure.tree.TreeUtil;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.io.IOException;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过公开入口验证新增工具，覆盖边界日期、不同加载器、深树和集合视图。
 */
public class UtilityExpansionTest {
    /**
     * 验证偏移量、月份步进和本地日期末尾的处理。
     */
    @Test
    void handlesDateOffsetsAndCalendarBoundaries() {
        assertThat(DateUtil.parseISO8601("2024-03-10T03:00:00-04:00").toInstant())
                .isEqualTo(Instant.parse("2024-03-10T07:00:00Z"));
        assertThat(DateUtil.formatHttpDate(DateUtil.date(0))).isEqualTo("Thu, 01 Jan 1970 00:00:00 GMT");
        assertThat(DateUtil.rangeToList(DateUtil.parseDate("2024-01-31"), DateUtil.parseDate("2024-04-01"),
                ChronoUnit.MONTHS)).extracting(DateUtil::formatDate)
                .containsExactly("2024-01-31", "2024-02-29", "2024-03-31");
        assertThat(LocalDateTimeUtil.endOfDay(LocalDate.of(2024, 2, 29), true))
                .isEqualTo(LocalDateTime.of(2024, 2, 29, 23, 59, 59));
        assertThat(LocalDateTimeUtil.toEpochMilli(LocalDate.of(2024, 2, 29), ZoneId.of("UTC")))
                .isEqualTo(Instant.parse("2024-02-29T00:00:00Z").toEpochMilli());
        assertThat(LocalDateTimeUtil.isWeekend(LocalDate.of(2024, 3, 2))).isTrue();
    }

    /**
     * 验证属性路径、忽略错误和反射方法名查找。
     */
    @Test
    void readsBeanPathsAndReflectsMembers() {
        NamedBean bean = BeanUtil.mapToBeanIgnoreCase(Map.of("NAME", "sample", "COUNT", "bad"), NamedBean.class, true);
        assertThat(BeanUtil.<String>getProperty(Map.of("item", bean), "item.name")).isEqualTo("sample");
        assertThat(bean.count).isZero();
        assertThat(BeanUtil.getPropertyDescriptor(NamedBean.class, "NAME", true)).isNotNull();
        assertThat(ReflectUtil.getMethodByNameIgnoreCase(NamedBean.class, "GETNAME").getName()).isEqualTo("getName");
        assertThat(ReflectUtil.getConstructors(NamedBean.class)).hasSize(1);
        assertThat(ReflectUtil.getPublicMethodNames(NamedBean.class)).contains("getName", "setName");
    }

    /**
     * 验证容器属性查询、单例注册和释放。
     */
    @Test
    void exposesSpringLookupAndSingletonLifecycle() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("test-profile");
            context.register(SpringUtil.class);
            context.refresh();
            assertThat(SpringUtil.getActiveProfile()).isEqualTo("test-profile");
            assertThat(SpringUtil.getProperty("missing.test.property", "fallback")).isEqualTo("fallback");
            SpringUtil.registerBean("expansionBean", new NamedBean());
            assertThat(SpringUtil.getBeanNamesForType(NamedBean.class)).containsExactly("expansionBean");
            SpringUtil.unregisterBean("expansionBean");
            assertThat(SpringUtil.getBeanNamesForType(NamedBean.class)).isEmpty();
        }
        assertThat(SpringUtil.getApplicationContext()).isNull();
    }

    /**
     * 验证 JDK 管理接口和系统属性的缺省行为。
     */
    @Test
    void readsSystemPropertiesAndManagementInterfaces() {
        assertThat(SystemUtil.getInt("easy4j.test.no.numeric.property", -7)).isEqualTo(-7);
        assertThat(SystemUtil.getJavaVersionNumber()).isEqualTo(Runtime.version().feature());
        assertThat(SystemUtil.getMemoryMXBean()).isNotNull();
        assertThat(SystemUtil.getTotalThreadCount()).isPositive();
        assertThat(SystemUtil.getSystemClasspath()).isNotEmpty();
    }

    /**
     * 验证发现结果可复用，实例仍独立，且不同加载器之间互不共享发现记录。
     */
    @Test
    void cachesSpiDiscoveryAndKeepsInstancesIndependent() {
        CountingLoader first = new CountingLoader(getClass().getClassLoader());
        CountingLoader second = new CountingLoader(getClass().getClassLoader());
        ServiceLoaderUtil.clearCache(Greeting.class);
        Greeting initial = ServiceLoaderUtil.loadList(Greeting.class, first).get(0);
        List<Greeting> next = ServiceLoaderUtil.loadList(Greeting.class, first);
        assertThat(next.get(0)).isNotSameAs(initial);
        next.clear();
        assertThat(first.requests.get()).isEqualTo(1);
        assertThat(ServiceLoaderUtil.loadList(Greeting.class, second)).hasSize(1);
        assertThat(second.requests.get()).isEqualTo(1);
        ServiceLoaderUtil.clearCache(Greeting.class);
        assertThat(ServiceLoaderUtil.loadList(Greeting.class, first)).hasSize(1);
        assertThat(first.requests.get()).isEqualTo(2);
    }

    /**
     * 验证同级排序、父链、截断、孤立节点和稳定的映射输出。
     */
    @Test
    void buildsAndQueriesTrees() {
        List<TreeNode<Integer>> flat = List.of(
                new TreeNode<>(2, 0, "second", 20), new TreeNode<>(3, 1, "leaf", 0),
                new TreeNode<>(1, 0, "first", 10), new TreeNode<>(7, 999, "orphan", 0));
        Tree<Integer> root = TreeUtil.buildSingle(flat, 0, new TreeNodeConfig().setChildrenKey("items"),
                (source, node) -> node.setId(source.getId()).setParentId(source.getParentId())
                        .setName(source.getName()).setWeight(source.getWeight()));
        assertThat(root.getChildren()).extracting(Tree::getId).containsExactly(1, 2);
        assertThat(TreeUtil.getParentsId(root.getNode(3), true)).containsExactly(3, 1, 0);
        assertThat(root.getNode(7)).isNull();
        assertThat(TreeUtil.filter(root, node -> Integer.valueOf(3).equals(node.getId())).getChildren())
                .extracting(Tree::getId).containsExactly(1);
        assertThat(root.toMap()).containsKey("items");
        Tree<Integer> limited = TreeUtil.buildSingle(flat, 0, new TreeNodeConfig().setDeep(1),
                (source, node) -> node.setId(source.getId()).setParentId(source.getParentId()));
        assertThat(limited.getNode(3)).isNull();
    }

    /**
     * 验证深树不会耗尽调用栈，并拒绝不可到达分支中的环。
     */
    @Test
    void processesDeepTreesAndRejectsCycles() {
        List<TreeNode<Integer>> chain = new ArrayList<>();
        for (int index = 1; index <= 20_000; index++) {
            chain.add(new TreeNode<>(index, index - 1, null, null));
        }
        Tree<Integer> root = TreeUtil.buildSingle(chain);
        assertThat(TreeUtil.flatten(root)).hasSize(20_001);
        assertThat(root.getNode(20_000)).isNotNull();
        assertThat(TreeUtil.cloneTree(root).getNode(20_000)).isNotNull();
        assertThatThrownBy(() -> TreeUtil.build(List.of(
                new TreeNode<>(1, 2, "cycle", null), new TreeNode<>(2, 1, "cycle", null))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证集合运算结果随源集合变化，快照独立于源数据。
     */
    @Test
    void usesLiveSetViewsAndCombinatorialCollections() {
        Set<Integer> left = Sets.newLinkedHashSet(List.of(1, 2));
        Set<Integer> right = Sets.newLinkedHashSet(List.of(2, 3));
        Sets.SetView<Integer> union = Sets.union(left, right);
        Set<Integer> copy = union.immutableCopy();
        left.add(4);
        assertThat(union).containsExactly(1, 2, 4, 3);
        assertThat(copy).containsExactly(1, 2, 3);
        assertThat(Sets.intersection(left, right)).containsExactly(2);
        assertThat(Sets.difference(left, right)).containsExactly(1, 4);
        Set<Integer> filtered = Sets.filter(left, value -> value % 2 == 0);
        filtered.clear();
        assertThat(left).containsExactly(1);
        assertThat(Sets.powerSet(Set.of(1, 2))).containsExactlyInAnyOrder(Set.of(), Set.of(1), Set.of(2), Set.of(1, 2));
        assertThat(Sets.cartesianProduct(Set.of(1), Set.of(2))).containsExactly(List.of(1, 2));
    }

    /**
     * Bean 属性读写夹具。
     */
    public static class NamedBean {
        private String name;
        private int count;

        /**
         * 读取名称字段。
         *
         * @return 当前名称
         */
        public String getName() {
            return name;
        }

        /**
         * 修改名称字段。
         *
         * @param name 新名称，可为空
         */
        public void setName(String name) {
            this.name = name;
        }

        /**
         * 修改计数字段。
         *
         * @param count 新计数
         */
        public void setCount(int count) {
            this.count = count;
        }
    }

    /**
     * 用于验证 SPI 发现行为的服务标记。
     */
    public interface Greeting {
    }

    /**
     * 通过测试资源登记的 SPI 提供者。
     */
    public static final class Salutation implements Greeting {
        /**
         * 每次服务实例化均创建一个新对象。
         */
        public Salutation() {
        }
    }

    /**
     * 统计指定服务资源的查询次数，资源仍由父加载器读取。
     */
    private static final class CountingLoader extends ClassLoader {
        private final AtomicInteger requests = new AtomicInteger();

        /**
         * 创建使用给定父加载器的独立发现上下文。
         *
         * @param parent 非空父加载器
         */
        private CountingLoader(ClassLoader parent) {
            super(parent);
        }

        /**
         * 对测试服务资源查询计数后交给父加载器。
         *
         * @param name 非空资源名称
         * @return 各匹配资源的 URL
         * @throws IOException 读取资源失败时抛出
         */
        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (name.equals("META-INF/services/" + Greeting.class.getName())) {
                requests.incrementAndGet();
            }
            return super.getResources(name);
        }
    }
}
