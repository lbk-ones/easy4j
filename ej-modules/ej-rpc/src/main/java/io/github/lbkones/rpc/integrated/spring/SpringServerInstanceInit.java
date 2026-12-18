/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.rpc.integrated.spring;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.ServerInstanceInit;
import io.github.lbkones.rpc.server.ServerMethodInvoke;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.*;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

/**
 * spring整合配置
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class SpringServerInstanceInit implements BeanNameAware, ServerInstanceInit, ApplicationContextAware, BeanFactoryAware {

    private ApplicationContext applicationContext;
    private BeanFactory beanFactory;
    private String beanName;

    @Override
    public void setBeanName(String name) {
        this.beanName = name;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        this.beanFactory = beanFactory;
    }


    public ListableBeanFactory getBeanFactory() {
        ListableBeanFactory factory = null == beanFactory ? applicationContext : (ListableBeanFactory) beanFactory;
        if (null == factory) {
            throw new IllegalArgumentException("No ConfigurableListableBeanFactory or ApplicationContext injected, maybe not in the Spring environment?");
        } else {
            return (ListableBeanFactory) factory;
        }
    }

    @Override
    public Object instance(RpcRequest request) {
        ListableBeanFactory beanFactory1 = getBeanFactory();
        String serviceName = request.getServiceName();
        Object instance = null;
        try {
            String classIdentify = request.getInterfaceIdentify();
            Class<?> classByClassIdentify = ServerMethodInvoke.getClassByClassIdentify(classIdentify);
            if (classByClassIdentify != null && !ListTs.isBasicType(classByClassIdentify)) {
                String serverName = IntegratedFactory.getConfig().getServer().getServerName();
                if (!StrUtil.equals(serviceName, serverName)) {
                    instance = beanFactory1.getBean(serviceName, classByClassIdentify);
                } else {
                    instance = beanFactory1.getBean(classByClassIdentify);
                }
            }
        } catch (Exception ignored) {
        }
        return instance;
    }
}
