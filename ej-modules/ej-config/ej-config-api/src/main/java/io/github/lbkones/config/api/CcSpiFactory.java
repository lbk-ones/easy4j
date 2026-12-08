package io.github.lbkones.config.api;

import easy4j.infra.common.utils.ListTs;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.base.starter.env.EnvironmentResource;
import org.springframework.core.env.ConfigurableEnvironment;
import easy4j.infra.common.utils.SysLog;

import java.util.List;
import java.util.ServiceLoader;

public class CcSpiFactory {

    public static final List<CcSpi> ccSpiList = ServiceLoader.load(CcSpi.class).stream()
            .map(ServiceLoader.Provider::get).toList();

    private static volatile CcSpi ccSpi = null;

    static CcSpi newClient() {
        return ServiceLoader.load(CcSpi.class).findFirst().orElseGet(DefaultCcSpi::new);
    }

    public static CcSpi get() {
        if (Easy4j.currentEnvironment() instanceof ConfigurableEnvironment environment
                && environment.getPropertySources().get(Easy4jConfigEnvironment.RESOURCE_NAME)
                    instanceof EnvironmentResource<?> resource
                && resource.getSource() instanceof CcSpi client) {
            return client;
        }
        if (ccSpi == null) {
            synchronized (CcSpiFactory.class) {
                if (ccSpi == null) {
                    ccSpi = ListTs.get(ccSpiList, 0);
                    if (null == ccSpi) {
                        ccSpi = new DefaultCcSpi();
                    }
                    String name = ccSpi.getName();
                    System.out.println(SysLog.compact("current config center is " + name));
                }
            }
        }
        return ccSpi;
    }
}
