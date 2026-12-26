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
package io.github.lbkones.dbaccess.diagnostics;

import io.github.lbkones.base.diagnostics.Easy4jFailureAnalyzer;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperFactoryBean;
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperScan;
import io.github.lbkones.dbaccess.orm.mapper.OrmParam;
import io.github.lbkones.dbaccess.orm.mapper.OrmQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * 使用独立的扫描包验证 Mapper 注册和创建失败的诊断，避免错误声明进入正常 ORM 夹具。
 * 每个用例单独创建并关闭 Spring 容器，绑定阶段不访问数据库。
 */
class OrmMapperFailureAnalysisTest {

    /**
     * 显式传入空白包名，区别于未指定参数时默认扫描所在包。
     */
    @OrmMapperScan(" ")
    static class BlankScan {
    }

    /**
     * 只扫描当前诊断用例所在包。
     */
    @OrmMapperScan
    static class MapperScan {
    }

    /**
     * 模拟缺少实现的业务方法。
     */
    interface UnboundMapper extends IDBAccessBase<String> {
        /**
         * 故意省略执行器与查询声明。
         *
         * @return 无法绑定的业务结果
         */
        String lookup();
    }

    /**
     * 模拟注解查询没有可映射的返回类型。
     */
    interface InvalidResultMapper extends IDBAccessBase<String> {
        /**
         * 使用不受支持的 void 返回值，查询文本不得出现在诊断中。
         */
        @OrmQuery("select 'private_query'")
        void lookup();
    }

    /**
     * 模拟两个形参使用了同一绑定名。
     */
    interface DuplicateNameMapper extends IDBAccessBase<String> {
        /**
         * 从第二个形参开始发生冲突，应通过序号定位。
         *
         * @param first 第一个参数
         * @param second 重名的第二个参数
         * @return 查询结果
         */
        @OrmQuery("select :private_name from private_query")
        String lookup(@OrmParam("private_name") int first, @OrmParam("private_name") int second);
    }

    /**
     * 通过真实的注册器检查空包名错误是否指向扫描声明。
     */
    @Test
    void reportsBlankScanPackage() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(BlankScan.class);
            var analysis = analyzeStartup(context);
            assertThat(analysis.getCause()).isInstanceOf(IllegalStateException.class);
            assertThat(analysis.getDescription()).contains(BlankScan.class.getName(), "扫描包名为空");
            assertThat(analysis.getAction()).contains("basePackageClasses");
        }
    }

    /**
     * 在扫描前占用接口对应的 Bean 名，诊断应定位到接口和冲突名称。
     */
    @Test
    void reportsBeanNameCollision() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean("unboundMapper", Object.class, Object::new);
            context.register(MapperScan.class);
            var analysis = analyzeStartup(context);
            assertThat(analysis.getCause()).isInstanceOf(IllegalStateException.class);
            assertThat(analysis.getDescription()).contains(UnboundMapper.class.getName(), "unboundMapper");
            assertThat(analysis.getAction()).contains("@OrmMapperScan", "重命名");
        }
    }

    /**
     * 直接注册未指定泛型的基础接口，验证工厂构造失败后仍能找到原始参数异常。
     */
    @Test
    void reportsUnresolvedEntity() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean("rawMapper", OrmMapperFactoryBean.class, IDBAccessBase.class, mock(IDBAccess.class));
            var analysis = analyzeStartup(context);
            assertThat(analysis.getCause()).isInstanceOf(IllegalArgumentException.class);
            assertThat(analysis.getDescription()).contains(IDBAccessBase.class.getName(), "实体类型");
            assertThat(analysis.getAction()).contains("IDBAccessBase<T>");
        }
    }

    /**
     * 给出需要在启动阶段创建的 Mapper 及对应的错误和修复提示。
     *
     * @return 每种绑定错误各一组用例
     */
    static Stream<Arguments> methodFailures() {
        return Stream.of(
                Arguments.of(UnboundMapper.class, "没有绑定执行器", "OrmMethodResolver"),
                Arguments.of(InvalidResultMapper.class, "返回类型", "List<T>"),
                Arguments.of(DuplicateNameMapper.class, "第 2 个参数", "@OrmParam"));
    }

    /**
     * 通过容器创建业务依赖，确认工厂方法抛出的异常能穿透 Spring 包装且不会泄露注解值。
     *
     * @param mapper 本次需要注入的接口
     * @param reason 应显示的错误说明
     * @param action 应给出的修复提示
     */
    @ParameterizedTest
    @MethodSource("methodFailures")
    void reportsInvalidMapperMethod(Class<?> mapper, String reason, String action) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(IDBAccess.class, () -> mock(IDBAccess.class));
            context.register(MapperScan.class);
            /*
             * FactoryBean 的代理按需创建。让业务 Bean 在启动时索取本例的接口，
             * 避免仅注册工厂而绕过方法绑定。
             */
            context.registerBean("consumer", Object.class, () -> context.getBean(mapper));
            var analysis = analyzeStartup(context);
            assertThat(analysis.getCause()).isInstanceOf(IllegalArgumentException.class);
            assertThat(analysis.getDescription()).contains(mapper.getName() + ".lookup", reason);
            assertThat(analysis.getAction()).contains(action);
            assertThat(analysis.getDescription() + analysis.getAction()).doesNotContain("private_query", "private_name");
        }
    }

    /**
     * 保留容器抛出的完整异常链，使用与应用启动相同的分析器定位诊断。
     *
     * @param context 已注册错误配置、尚未刷新的测试容器
     * @return 命中本次启动错误的分析结果
     */
    private FailureAnalysis analyzeStartup(AnnotationConfigApplicationContext context) {
        RuntimeException failure = assertThrows(RuntimeException.class, context::refresh);
        FailureAnalysis analysis = new Easy4jFailureAnalyzer().analyze(failure);
        assertThat(analysis).isNotNull();
        return analysis;
    }
}
