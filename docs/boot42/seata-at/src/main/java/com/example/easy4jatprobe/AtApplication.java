package com.example.easy4jatprobe;

import io.github.lbkones.base.starter.Easy4JStarter;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 在两个独立进程中运行同一个单节点应用，每个进程仅访问自己的验证库。
 * 连接池和事务客户端在应用关闭时随容器释放。
 */
@Easy4JStarter
@EnableFeignClients(clients = BranchClient.class)
public class AtApplication {

    /**
     * 使用初始化器对应的 SCA 启动入口和显式事务依赖。
     *
     * @param args 进程启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(AtApplication.class, args);
    }
}
