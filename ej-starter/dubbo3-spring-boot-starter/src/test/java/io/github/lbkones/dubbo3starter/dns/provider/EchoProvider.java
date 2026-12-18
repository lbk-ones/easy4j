package io.github.lbkones.dubbo3starter.dns.provider;

import io.github.lbkones.dubbo3starter.dns.EchoService;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;
import io.github.lbkones.nacosdubbo3.NacosConfigChangedEvent;
import org.apache.dubbo.config.annotation.DubboService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringBootVersion;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

/**
 * 提供进程把同一测试契约分别导出到 Dubbo 和 Easy4j RPC。
 * 通过事件刷新业务字段，验证 Nacos 推送和删除回退。
 */
@DubboService(version = "1.0.0")
@RpcService(serviceName = "wire-echo", version = "1.0.0")
public class EchoProvider implements EchoService {

    @Autowired
    private Environment environment;

    @Value("${probe.message}")
    private volatile String message;

    /**
     * 回显实际进程的依赖版本，防止跨版本用例误用消费端的类路径。
     *
     * @param label 消费端的测试标记
     * @param id 待确认精度的长整数
     * @return 提供端版本及回显参数
     */
    @Override
    public String runtime(String label, long id) {
        return SpringBootVersion.getVersion() + "/" + label + "/" + id;
    }

    /**
     * 推送在 Nacos 回调线程发生，读取已更新的有效值并发布给 Dubbo 工作线程。
     *
     * @param change 当前应用的单文件变更
     */
    @EventListener
    public void onConfigChange(NacosConfigChangedEvent change) {
        if (change.keys().contains("probe.message")) {
            message = environment.getRequiredProperty("probe.message");
        }
    }

    /**
     * 返回从启动绑定或最近一次通知中获取的有效配置。
     *
     * @return 提供端配置值
     */
    @Override
    public String echo() {
        return message;
    }

    /**
     * 模拟具有公开消息的业务失败。
     *
     * @return 此方法始终抛出异常
     * @throws EasyException 用于验证业务错误转换
     */
    @Override
    public EasyResult<String> fail() {
        throw EasyException.wrap("dns-probe-failed");
    }
}
