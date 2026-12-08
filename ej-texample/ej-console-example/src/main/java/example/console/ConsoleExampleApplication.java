package example.console;

import easy4j.infra.base.starter.Easy4JStarter;
import easy4j.infra.log.operate.EnableEasy4jOperateLog;
import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.module.mybatisplus.codegen.servlet.EnableCodeGen;
import org.springframework.boot.SpringApplication;

/**
 * 控制台功能的独立示例入口。
 */
@Easy4JStarter(serverPort = 9088, serverName = "console-example")
@EnableEasy4jOperateLog
@EnableCodeGen
//@EnableEasy4jRpc
public class ConsoleExampleApplication {
    public static void main(String[] args) {
        SpringApplication.run(ConsoleExampleApplication.class, args);
    }
}
