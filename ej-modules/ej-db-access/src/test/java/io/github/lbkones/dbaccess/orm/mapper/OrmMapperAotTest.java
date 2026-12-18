package io.github.lbkones.dbaccess.orm.mapper;

import io.github.lbkones.dbaccess.orm.IDBAccess;
import org.junit.jupiter.api.Test;
import org.springframework.aot.generate.DefaultGenerationContext;
import org.springframework.aot.generate.GeneratedFiles;
import org.springframework.aot.generate.InMemoryGeneratedFiles;
import org.springframework.aot.generate.NameGenerator;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.aot.ApplicationContextAotGenerator;
import org.springframework.javapoet.ClassName;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * 复用 ORM 服务测试包中的 Mapper，验证 Spring AOT 为扫描接口生成的类型信息。
 * 每次测试单独创建并关闭容器，只生成内存源码，不创建数据库连接。
 */
@OrmMapperScan(basePackageClasses = IDBAccess.class)
class OrmMapperAotTest {

    /**
     * 验证生成的工厂定义保留具体 Mapper 类型，使 AOT 应用可按接口执行构造器注入。
     *
     * @throws IOException 读取生成的 Java 源码失败时抛出
     */
    @Test
    void retainsMapperObjectTypeInGeneratedBeanDefinition() throws IOException {
        var files = new InMemoryGeneratedFiles();
        var names = new NameGenerator(ClassName.get(OrmMapperAotTest.class));
        var generation = new DefaultGenerationContext(names, files);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(OrmMapperAotTest.class);
            new ApplicationContextAotGenerator().processAheadOfTime(context, generation);
            generation.writeGeneratedContent();
        }

        /*
         * 普通扫描已设置类型属性，但 AOT 默认过滤该属性，构造参数仍会出现接口类名。
         * 因此只检查属性赋值语句，不能仅凭源码中存在 Mapper 类名判定通过。
         */
        String assignment = "setAttribute(\"" + FactoryBean.OBJECT_TYPE_ATTRIBUTE + "\",";
        for (String path : files.getGeneratedFiles(GeneratedFiles.Kind.SOURCE).keySet()) {
            String source = files.getGeneratedFileContent(GeneratedFiles.Kind.SOURCE, path);
            if (source.lines().anyMatch(line -> line.contains(assignment) && line.contains("GeneratedMapper.class"))) {
                return;
            }
        }
        fail("AOT 生成的 Mapper 工厂定义缺少 GeneratedMapper 的接口类型属性");
    }
}
