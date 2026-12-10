package easy4j.module.mybatisplus;

import easy4j.infra.base.properties.MybatisProperties;
import org.springframework.beans.BeanUtils;

/**
 * 保留 MyBatis-Plus 的应用注入类型，实际配置由基础模块绑定。
 */
public class MybatisPlusProperties extends MybatisProperties {
    /**
     * 使用基础模块的默认 MyBatis 属性。
     */
    public MybatisPlusProperties() {
    }

    /**
     * 创建供模块使用的配置快照。
     *
     * @param properties 统一绑定的 MyBatis 属性
     */
    public MybatisPlusProperties(MybatisProperties properties) {
        BeanUtils.copyProperties(properties, this);
    }
}
