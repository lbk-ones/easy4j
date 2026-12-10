package io.github.lbkones.encryption.config;

import cn.hutool.core.text.StrPool;
import cn.hutool.core.util.StrUtil;
import easy4j.infra.base.properties.ApiEncryptionProperties;
import org.springframework.beans.BeanUtils;

import java.util.stream.Stream;

/**
 * 加密模块的运行时视图，补充框架内部接口的排除规则。
 */
public class EncryptionProperties extends ApiEncryptionProperties {
    /**
     * 使用统一的默认加密配置。
     */
    public EncryptionProperties() {
    }

    /**
     * 从当前应用的统一模型提取加密模块的配置。
     *
     * @param properties 统一绑定的 API 加密配置
     */
    public EncryptionProperties(ApiEncryptionProperties properties) {
        BeanUtils.copyProperties(properties, this);
    }

    /**
     * 合并框架内建排除项与应用配置的排除包。
     *
     * @return 逗号分隔的包名前缀
     */
    @Override
    public String getSkipList() {
        return String.join(StrPool.COMMA, Stream.of(
                "com.alibaba.druid",
                "com.github.xiaoymin.knife4j",
                "easy4j.",
                "io.github.lbkones.",
                "org.springdoc.",
                "de.codecentric.boot.admin.",
                "org.springframework.boot.actuate",
                super.getSkipList()
        ).filter(StrUtil::isNotBlank).toList());
    }
}
