package {{package}}.config;

import {{package}}.mapper.NoteMapper;
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 以笔记 Mapper 所在包为扫描边界，复用应用的默认数据源。
 */
@Configuration(proxyBeanMethods = false)
@OrmMapperScan(basePackageClasses = NoteMapper.class)
public class NoteOrmConfig {
}
