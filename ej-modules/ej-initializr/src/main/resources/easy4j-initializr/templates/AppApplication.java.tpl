package {{package}};

import org.springframework.boot.SpringApplication;
{{imports}}
/**
 * {{artifact}} 的应用入口，从根包扫描业务组件，连接和后台任务由容器管理。
 */
{{annotations}}public class AppApplication {

    /**
     * 加载应用配置并启动服务，支持通过命令行覆盖端口等启动项。
     *
     * @param args Spring Boot 参数
     */
    public static void main(String[] args) {
        SpringApplication.run(AppApplication.class, args);
    }
}
