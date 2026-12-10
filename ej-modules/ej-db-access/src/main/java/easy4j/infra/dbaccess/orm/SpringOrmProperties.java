package easy4j.infra.dbaccess.orm;

import easy4j.infra.base.properties.OrmProperties;
import org.springframework.beans.BeanUtils;

/**
 * 保留数据库访问模块原有的 ORM 配置类型，字段统一由基础模块定义。
 */
public class SpringOrmProperties extends OrmProperties {
    public static final String ORM_PREFIX = "easy4j.orm";

    /**
     * 创建没有全局覆盖项的 ORM 配置。
     */
    public SpringOrmProperties() {
    }

    /**
     * 将统一配置交给原有数据库访问接口。
     *
     * @param properties 基础模块绑定的覆盖项，可为空
     */
    public SpringOrmProperties(OrmProperties properties) {
        if (properties != null) {
            BeanUtils.copyProperties(properties, this);
        }
    }
}
