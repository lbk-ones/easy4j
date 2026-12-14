package easy4j.dns.consumer;

import easy4j.dns.EchoService;
import easy4j.infra.base.starter.Easy4JStarter;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;

/**
 * 只扫描消费端包，不提供直连地址，强制经注册中心发现服务。
 * 测试进程关闭 Spring 容器时由 Dubbo 释放代理。
 */
@Easy4JStarter
@EnableDubbo
public class ConsumerApplication {

    @DubboReference(version = "1.0.0", retries = 0, timeout = 3000)
    public EchoService echoService;
}
