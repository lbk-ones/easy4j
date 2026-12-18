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
package io.github.lbkones.mybatisplus.Gen;

import io.github.lbkones.pure.net.ConnectionString;
import com.baomidou.mybatisplus.generator.FastAutoGenerator;
import com.baomidou.mybatisplus.generator.config.rules.NamingStrategy;
import com.baomidou.mybatisplus.generator.engine.FreemarkerTemplateEngine;
import io.github.lbkones.pure.core.Desc;

import java.nio.file.Paths;

@Desc("测试mybatis代码生成")
public class ExampleTest {
    /**
     * 演示将简写拆分为 MyBatis-Plus 原生生成器所需的 JDBC 参数。
     *
     * @param args 命令行参数，示例未使用
     */
    public static void main(String[] args) {

        String s = Paths.get(System.getProperty("user.dir")) + "/ej-modules/ej-mybatisplus/src/main/java";
        System.out.println(s);

        ConnectionString db = ConnectionString.parse("jdbc:mysql://localhost:3306/vcc_portal_v1@root:123456");
        FastAutoGenerator.create(db.url(), db.username(), db.password())
                .globalConfig(builder -> builder
                        .author("bokun.li")
                        .outputDir(s)
                        .commentDate("yyyy-MM-dd")
                        .enableSpringdoc()
                )
                .packageConfig(builder -> builder
                        .parent("io.github.lbkones.mybatisplus")
                        .entity("domains")
                        .controller("controller")
                        .mapper("mapper")
                        .service("service")
                        .serviceImpl("service.impl")
                        .xml("mapper.xml")
                )
                .strategyConfig(builder -> builder
                        .addExclude("flyway_schema_history_portal", "key_idempotent", "leaf_alloc", "sys_log_record")
                        .addTablePrefix("tb_")// 将 tb_前缀去掉
                        .entityBuilder()
                        .columnNaming(NamingStrategy.underline_to_camel)
                        .enableLombok()
                        .controllerBuilder()
                        //.disable() // 不生成 controller
                        .enableRestStyle() // 启用 REST 风格
                )
                .templateEngine(new FreemarkerTemplateEngine())
                .execute();
    }
}
