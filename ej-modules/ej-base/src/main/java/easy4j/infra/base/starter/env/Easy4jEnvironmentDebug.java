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
        return "easy4j-module-base-debug";
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 启用启动调试时输出属性源名称及可枚举属性数量，避免读取或展示具体值。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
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
