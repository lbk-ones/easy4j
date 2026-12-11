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

import easy4j.infra.common.annotations.Desc;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.exception.ExceptionList;
import easy4j.infra.common.shell.AbstractShell.ExitCodeException;
import easy4j.infra.common.shell.ShellExecutor;
import easy4j.infra.common.utils.MonitoredBlockingQueue.QueueMetrics;
import easy4j.infra.common.utils.config.ConfigFormatDetector;
import easy4j.infra.common.utils.delay.DelayTaskExecutor;
import easy4j.infra.common.utils.delay.TaskRunner;
import easy4j.infra.common.utils.lambda.EasyLambda;
import easy4j.infra.common.utils.lambda.SFunction;
import easy4j.infra.common.utils.servletmvc.MimeType;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.bean.TypeUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证原包名可以调用迁入 ej-pure 的工具，以及新旧入口的行为和共享状态。
 */
class PureUtilitiesMigrationTest {

    /**
     * 验证原包名中的系统配置键保持相同，两个枚举的显式访问器仍返回原来的值。
     */
    @Test
    void preservesConstantsAndEnumAccessorsAfterRemovingLombok() {
        assertThat(SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP).isEqualTo("easy4j.nacos-config-group");
        assertThat(io.github.lbkones.pure.system.SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP)
                .isEqualTo(SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP);
        assertThat(SysConstant.DOT).isEqualTo(SP.DOT);
        assertThat(DbType.getDbType("MySQL")).isSameAs(DbType.MYSQL);
        assertThat(DbType.MYSQL.getDb()).isEqualTo("mysql");
        assertThat(DbType.MYSQL.getDesc()).isEqualTo("MySql数据库");
        assertThat(DbType.getDbType(null)).isSameAs(DbType.OTHER);
        assertThat(MimeType.fromFileName("config.JSON")).isSameAs(MimeType.APPLICATION_JSON);
        assertThat(MimeType.APPLICATION_JSON.getBaseMimeType()).isEqualTo("application/json");
        assertThat(MimeType.APPLICATION_JSON.getFullMimeTypeWithUtf8()).isEqualTo("application/json;charset=UTF-8");
        assertThat(MimeType.IMAGE_PNG.getFullMimeTypeWithUtf8()).isEqualTo("image/png");
    }

    /**
     * 验证旧包计时器可记录阶段并在开启新任务时清空阶段，SLF4J 日志出口可直接调用。
     */
    @Test
    void recordsAndResetsStopwatchStepsWithSlf4jLogging() {
        EStopWatch stopwatch = new EStopWatch("migration");
        long elapsed = stopwatch.step("first");
        assertThat(stopwatch.getLog()).containsExactly("first: " + elapsed + " ms");
        stopwatch.prettyPrint();
        stopwatch.startTask("second");
        assertThat(stopwatch.getLog()).isEmpty();
    }

    /**
     * 通过旧包执行器读取本地 JDK 的标准输出，并验证错误命令仍提供进程退出码。
     *
     * @throws IOException 无法启动本地 JDK 或读取标准输出时抛出
     */
    @Test
    void executesCommandsAndPreservesExitExceptions() throws IOException {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        String java = Path.of(System.getProperty("java.home"), "bin", executable).toString();
        assertThat(ShellExecutor.execCommand(null, new String[]{java, "--list-modules"}, 10_000))
                .contains("java.base@");
        assertThatThrownBy(() -> ShellExecutor.execCommand(
                null, new String[]{java, "--easy4j-invalid-test-option"}, 10_000))
                .isInstanceOfSatisfying(ExitCodeException.class, exception ->
                        assertThat(exception.getExitCode()).isNotZero());
    }

    /**
     * 验证延时执行器保持零延时同步运行及正延时由工作线程执行的行为。
     *
     * @throws InterruptedException 测试线程等待延时任务时被中断
     */
    @Test
    void submitsImmediateAndDelayedTasksThroughTheLegacyExecutor() throws InterruptedException {
        DelayTaskExecutor executor = new DelayTaskExecutor();
        CountDownLatch complete = new CountDownLatch(1);
        AtomicReference<String> worker = new AtomicReference<>();
        try {
            Thread caller = Thread.currentThread();
            executor.submit(null, 0, ignored -> assertThat(Thread.currentThread()).isSameAs(caller));
            executor.submit("delayed", 25, value -> {
                worker.set(Thread.currentThread().getName() + value);
                complete.countDown();
            });
            assertThat(complete.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(worker.get()).startsWith("Thread-delay-task-runner-pool-").endsWith("delayed");
        } finally {
            executor.shutdown();
        }
    }

    /**
     * 验证泛型提取与正则逐字符转义通过旧包和新接口得到相同结果。
     *
     * @throws NoSuchFieldException 测试用泛型字段缺失时抛出
     */
    @Test
    void preservesTypeAndRegexOperations() throws NoSuchFieldException {
        Type mapType = TypeSamples.class.getDeclaredField("mapping").getGenericType();
        Type setType = TypeSamples.class.getDeclaredField("ids").getGenericType();
        Type collectionType = TypeSamples.class.getDeclaredField("numbers").getGenericType();
        assertThat(TypeUtils.getMapKeyAndValueType(mapType)).containsExactly(String.class, List.class);
        assertThat(TypeUtil.getMapKeyAndValueType(mapType)).containsExactly(String.class, List.class);
        assertThat(TypeUtils.getSetType(setType)).isEqualTo(Long.class);
        assertThat(TypeUtil.getCollectionType(collectionType)).isEqualTo(Object.class);
        assertThat(TypeUtils.getCollectionType(String.class)).isNull();

        String input = "q.+[a]<b>\\";
        String escaped = RegexEscapeUtils.escapeRegex(input);
        assertThat(escaped).isEqualTo("q\\.\\+\\[a\\]\\<b\\>\\\\");
        assertThat(StrUtil.escapeRegex(input)).isEqualTo(escaped);
        assertThat(Pattern.matches(escaped, input)).isTrue();
    }

    /**
     * 验证旧包和新包的枚举注册入口共用一个状态表，并保留异常列表与队列指标的旧类型。
     */
    @Test
    void sharesRegistryAndRetainsLegacyCollectionTypes() {
        HeldValue value = new HeldValue("shared");
        ObjectHolder.INSTANCE.setObject("pure-utilities-test", value);
        assertThat(io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.getObject("pure-utilities-test")).isSameAs(value);
        assertThat(io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.getOrNewObject(HeldValue.class, null)).isSameAs(value);
        assertThat(ObjectHolder.INSTANCE.getObject(HeldValue.class)).isSameAs(value);

        ExceptionList<String> errors = new ExceptionList<>();
        errors.addAll(List.of("first", "second"));
        assertThat(errors.toString()).isEqualTo("first,second");
        assertThat(SP.EMPTY_ARRAY).isSameAs(io.github.lbkones.pure.text.SP.EMPTY_ARRAY);

        MonitoredBlockingQueue<String> queue = new MonitoredBlockingQueue<>(new LinkedBlockingQueue<>(2));
        assertThat(queue.offer("first")).isTrue();
        assertThat(queue.offer("second")).isTrue();
        assertThat(queue.offer("excess")).isFalse();
        assertThat(queue.poll()).isEqualTo("first");
        QueueMetrics metrics = queue.getMetrics();
        assertThat(metrics.toString()).contains("currentSize=1", "enqueueCount=2", "dequeueCount=1", "maxSize=2");
    }

    /**
     * 验证配置格式识别、业务状态码上的旧注解以及旧接口声明的 Lambda 仍可使用。
     *
     * @throws NoSuchFieldException 业务状态码字段不存在时抛出
     */
    @Test
    void preservesConfigMetadataAndCallbacks() throws NoSuchFieldException {
        assertThat(ConfigFormatDetector.detect("name=value\n# comment")).isEqualTo("properties");
        assertThat(io.github.lbkones.pure.io.ConfigFormatDetector.detect("server:\n  port: 8080")).isEqualTo("yml");
        assertThat(ConfigFormatDetector.detect("# comment")).isEqualTo("unknown");
        assertThat(ConfigFormatDetector.detect("port: 8080")).isEqualTo("unknown");
        assertThat(BusCode.class.getDeclaredField("A00001").getAnnotation(Desc.class).value()).isNotEmpty();

        SFunction<TypeSamples, Map<String, List<Integer>>> extractor = TypeSamples::getMapping;
        assertThat(EasyLambda.getFieldName(extractor)).isEqualTo("mapping");
        StringBuilder output = new StringBuilder();
        TaskRunner<String> runner = output::append;
        runner.run("task");
        assertThat(output.toString()).isEqualTo("task");
    }

    /**
     * 验证含加号的文件路径可解析，且 JAR 递归扫描不会包含前缀相同的其他包。
     *
     * @param temporary JUnit 为本次测试创建并清理的临时目录
     * @throws Exception 创建测试资源或扫描失败时抛出
     */
    @Test
    void scansDirectoriesAndJarPackageBoundaries(@TempDir Path temporary) throws Exception {
        Path classes = Files.createDirectory(temporary.resolve("classes+path"));
        Path folder = Files.createDirectories(classes.resolve("fixture/files"));
        Files.write(folder.resolve("Top.class"), new byte[0]);

        Path jar = temporary.resolve("fixture.jar");
        try (JarOutputStream entries = new JarOutputStream(Files.newOutputStream(jar))) {
            for (String name : List.of(
                    "fixture/jarroot/",
                    "fixture/jarroot/Top.class",
                    "fixture/jarroot/Top$Nested.class",
                    "fixture/jarroot/sub/Child.class",
                    "fixture/jarrootExtra/Unrelated.class")) {
                entries.putNextEntry(new JarEntry(name));
                entries.closeEntry();
            }
        }

        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        URL[] urls = {classes.toUri().toURL(), jar.toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, null)) {
            thread.setContextClassLoader(loader);
            assertThat(PackageScanner.scanPackageForClassName("fixture.files", false))
                    .containsExactly("fixture.files.Top");
            assertThat(io.github.lbkones.pure.system.PackageScanner.scanPackageForClassName("fixture.jarroot", true))
                    .containsExactly("fixture.jarroot.Top", "fixture.jarroot.sub.Child");
            assertThat(PackageScanner.scanPackageForClassName("fixture.jarroot", false))
                    .containsExactly("fixture.jarroot.Top");
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    /**
     * 声明具有代表性的泛型字段，供反射与方法引用测试使用。
     */
    private static final class TypeSamples {
        private Map<String, List<Integer>> mapping;
        private Set<Long> ids;
        private Collection<? extends Number> numbers;

        /**
         * 导出字段读取方法，供方法引用测试识别属性名。
         *
         * @return 映射字段，未设置时可为空
         */
        public Map<String, List<Integer>> getMapping() {
            return mapping;
        }
    }

    /**
     * 用于验证类型查询的独立值类型，避免匹配其他被注册的对象。
     *
     * @param text 用于标识本次注册值的文本
     */
    private record HeldValue(String text) {
    }
}
