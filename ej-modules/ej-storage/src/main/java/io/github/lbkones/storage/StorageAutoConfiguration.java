package io.github.lbkones.storage;

import io.github.lbkones.base.properties.Config;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.StorageProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.io.IOException;

/**
 * 在配置了命名存储时创建后端集合。基础读写不依赖数据库或 Servlet 容器。
 */
@AutoConfiguration(after = Config.class)
@Conditional(StorageAutoConfiguration.Configured.class)
public class StorageAutoConfiguration {

    /**
     * 在 Bean 定义阶段识别单实例、命名简写及结构化配置，不解析客户端或建立网络连接。
     */
    static final class Configured implements Condition {

        /**
         * 通过绑定模型识别 Map 中的动态实例名。
         *
         * @param context 提供启动环境的条件上下文
         * @param metadata 当前配置类元数据
         * @return 至少存在一个存储实例时为真
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Binder.get(context.getEnvironment()).bind("easy4j.storage", StorageProperties.class)
                    .map(StorageProperties::configured).orElse(false);
        }
    }

    /**
     * 创建应用级管理器；容器关闭时释放每个客户端。
     *
     * @param properties 本次启动绑定的配置
     * @return 可并发复用的管理器
     * @throws IOException 目录初始化失败
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public StorageManager storageManager(EjSysProperties properties) throws IOException {
        return new StorageManager(properties.getStorage());
    }
}
