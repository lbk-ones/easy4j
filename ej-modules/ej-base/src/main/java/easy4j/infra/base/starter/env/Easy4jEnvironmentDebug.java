package easy4j.infra.base.starter.env;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.common.utils.SysConstant;
import easy4j.infra.common.utils.SysLog;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import java.util.Properties;

/**
 * debug 日志
 * @since 2.1.5
 */
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER + 3000)
public class Easy4jEnvironmentDebug extends AbstractEasy4jEnvironment{

    @Override
    public String getName() {
        return "environment-debug";
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (StrUtil.equals("true", environment.getProperty(SysConstant.EASY4J_ENV_DEBUG))) {
            for (PropertySource<?> source : environment.getPropertySources()) {
                String description = source.getName();
                if (source instanceof EnumerablePropertySource<?> enumerable) {
                    description += " (" + enumerable.getPropertyNames().length + " properties)";
                }
                System.out.println(SysLog.compact(description));
            }
        }
    }
}
