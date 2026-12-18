package io.github.lbkones.dbaccess.orm.mapper;

import org.springframework.aot.generate.GenerationContext;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.aot.BeanRegistrationAotContribution;
import org.springframework.beans.factory.aot.BeanRegistrationAotProcessor;
import org.springframework.beans.factory.aot.BeanRegistrationCode;
import org.springframework.beans.factory.aot.BeanRegistrationCodeFragmentsDecorator;
import org.springframework.beans.factory.support.RegisteredBean;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.javapoet.CodeBlock;

import java.util.function.Predicate;

/**
 * 在 Spring AOT 生成注册代码时保留 Easy4j Mapper 的接口类型，供构造器按类型注入。
 * 仅参与构建，不实例化 Mapper、访问数据库或参与运行时请求。
 */
final class OrmMapperAotProcessor implements BeanRegistrationAotProcessor {

    /**
     * 只处理扫描器登记的 ORM 工厂，其他 Bean 继续沿用原有生成规则。
     *
     * @param registeredBean Spring 正在处理的注册项
     * @return 保留 Mapper 类型属性的生成规则，无需参与时返回 null
     */
    @Override
    public BeanRegistrationAotContribution processAheadOfTime(RegisteredBean registeredBean) {
        var definition = registeredBean.getMergedBeanDefinition();
        if (!OrmMapperFactoryBean.class.getName().equals(definition.getBeanClassName())
                || !(definition.getAttribute(FactoryBean.OBJECT_TYPE_ATTRIBUTE) instanceof Class<?>)) {
            return null;
        }
        /*
         * 工厂的泛型是 Object，只有扫描阶段写入的属性能在创建代理前确定业务接口。
         * Spring 默认跳过自定义属性，生成时只额外放行这个键，保留其他处理器的选择。
         */
        return BeanRegistrationAotContribution.withCustomCodeFragments(original ->
                new BeanRegistrationCodeFragmentsDecorator(original) {
                    /**
                     * 委托 Spring 输出属性及构造参数，沿用其类型引用和可见性处理。
                     *
                     * @param context 本次生成上下文
                     * @param registration 当前工厂的注册代码
                     * @param beanDefinition 扫描器创建的工厂定义
                     * @param attributes 已有的属性过滤规则
                     * @return 包含业务接口类型的属性设置代码
                     */
                    @Override
                    public CodeBlock generateSetBeanDefinitionPropertiesCode(
                            GenerationContext context, BeanRegistrationCode registration,
                            RootBeanDefinition beanDefinition, Predicate<String> attributes) {
                        return super.generateSetBeanDefinitionPropertiesCode(context, registration,
                                beanDefinition, attributes.or(FactoryBean.OBJECT_TYPE_ATTRIBUTE::equals));
                    }
                });
    }
}
