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

import io.github.lbkones.rpc.integrated.ConnectionManager;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanNameAware;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 在 Spring 宿主中延迟获取应用数据源，注册库使用独立连接，关闭连接时遵守容器的释放约定。
 */
public class SpringConnectionManager implements ConnectionManager, ApplicationContextAware, BeanNameAware {
    ApplicationContext context;

    String beanName;

    volatile DataSource dataSource;

    /**
     * 保存 Spring 分配的组件名称。
     *
     * @param name 当前组件的名称
     */
    @Override
    public void setBeanName(String name) {
        beanName = name;
    }

    /**
     * 记录提供应用数据源的容器，待首次访问注册库时解析。
     *
     * @param applicationContext 当前应用上下文
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        context = applicationContext;
    }


    /**
     * 在当前容器中查找数据源，后续访问复用同一实例。
     *
     * @return 宿主的注册数据源
     */
    @Override
    public DataSource getDataSource() {
        if (dataSource == null) {
            synchronized (SpringConnectionManager.class) {
                if (dataSource == null) {
                    dataSource = context.getBean(DataSource.class);
                }
            }
        }
        return dataSource;
    }

    /**
     * 借用独立连接，避免注册库建表变更业务事务的提交状态。
     *
     * @return 需要显式归还的连接
     * @throws SQLException 借用失败
     */
    @Override
    public Connection getConnection() throws SQLException {
        return getDataSource().getConnection();
    }

    /**
     * 通过 Spring 的数据源工具归还所借用的连接。
     *
     * @param connection 待释放的连接
     */
    @Override
    public void releaseConnection(Connection connection) {
        DataSourceUtils.releaseConnection(connection, getDataSource());
    }
}
