package io.github.lbkones.dubbo3starter.dns.consumer;

import io.github.lbkones.dubbo3starter.dns.EchoService;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcProxy;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;

/**
 * 只扫描消费端包。Dubbo 强制经注册中心发现服务，Easy4j RPC 直连提供端随机端口。
 * 测试进程关闭 Spring 容器时由各集成模块释放代理。
 */
@Easy4JStarter
@EnableDubbo
@EnableEasy4jRpc
public class ConsumerApplication {

    @DubboReference(version = "1.0.0", retries = 0, timeout = 3000)
    public EchoService echoService;

    @RpcProxy(value = "wire-echo", protocol = "easy4j", serialization = "KRYO", invokeRetryMaxCount = 0)
    public EchoService binary;

    @RpcProxy(value = "wire-echo", protocol = "easy4j", serialization = "JACKSON", invokeRetryMaxCount = 0)
    public EchoService json;

    @RpcProxy(value = "wire-echo", protocol = "http", invokeRetryMaxCount = 0)
    public EchoService http;
}
