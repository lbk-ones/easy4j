package example.console;

import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 仅在需要验证 JDBC 注册中心时启用 RPC。
 */
@Configuration
@Profile("rpc")
@EnableEasy4jRpc(basePackage = "example.console")
public class ExampleRpcConfig {
}
