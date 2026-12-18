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
package io.github.lbkones.jpa;

import org.hibernate.boot.Metadata;
import org.hibernate.boot.spi.BootstrapContext;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.integrator.spi.Integrator;
import org.hibernate.mapping.Column;
import org.hibernate.mapping.Component;
import org.hibernate.mapping.PersistentClass;
import org.hibernate.mapping.Property;
import org.hibernate.service.spi.SessionFactoryServiceRegistry;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;

/**
 * 在 Hibernate 创建会话工厂时把实体和字段上的注释写入表、列映射。
 * 集成器无状态，可在多个会话工厂间共享，不保留启动上下文或数据库资源。
 *
 * @date 2023/5/29
 */
public class CommentIntegrator implements Integrator {
    public static final CommentIntegrator INSTANCE = new CommentIntegrator();

    /**
     * 创建独立的集成器，兼容通过无参构造器加载的场景。
     */
    public CommentIntegrator() {
        super();
    }

    /**
     * 由 Hibernate 7 在映射编译完成后调用，在生成建表语句前补充注释。
     *
     * @param metadata 已编译的实体映射
     * @param bootstrapContext 当前会话工厂的启动上下文
     * @param sessionFactory 正在创建的会话工厂
     */
    @Override
    public void integrate(Metadata metadata, BootstrapContext bootstrapContext,
                          SessionFactoryImplementor sessionFactory) {
        processComment(metadata);
    }

    /**
     * 会话工厂关闭时不需要额外释放资源。
     *
     * @param sessionFactoryImplementor 正在关闭的会话工厂
     * @param sessionFactoryServiceRegistry 会话工厂的服务注册表
     */
    @Override
    public void disintegrate(SessionFactoryImplementor sessionFactoryImplementor,
                             SessionFactoryServiceRegistry sessionFactoryServiceRegistry) {
    }

    /**
     * 按实体、主键和普通属性的顺序应用注释。
     *
     * @param metadata 当前会话工厂的实体映射
     */
    private void processComment(Metadata metadata) {
        for (PersistentClass persistentClass : metadata.getEntityBindings()) {
            Class<?> clz = persistentClass.getMappedClass();
            if (clz.isAnnotationPresent(Comment.class)) {
                Comment comment = clz.getAnnotation(Comment.class);
                persistentClass.getTable().setComment(comment.value());
            }

            /*
             * 使用 IdClass 时主键可能没有独立属性，需要遍历复合主键映射中的各个字段。
             */
            Property identifierProperty = persistentClass.getIdentifierProperty();
            if (identifierProperty != null) {
                fieldComment(persistentClass, identifierProperty.getName());
            } else {
                Component component = persistentClass.getIdentifierMapper();
                if (component != null) {
                    for (Property property : component.getProperties()) {
                        fieldComment(persistentClass, property.getName());
                    }
                }
            }

            List<Property> declaredProperties = persistentClass.getDeclaredProperties();
            for (Property declaredProperty : declaredProperties) {
                String name = declaredProperty.getName();
                fieldComment(persistentClass, name);
            }

        }
    }

    /**
     * 将实体或父类字段的注释应用到映射的第一列，找不到字段时保留原值。
     *
     * @param persistentClass Hibernate 实体映射
     * @param columnName 映射中的 Java 字段名
     */
    private void fieldComment(PersistentClass persistentClass, String columnName) {
        Field field = null;
        try {
            field = persistentClass.getMappedClass().getDeclaredField(columnName);
            field = persistentClass.getMappedClass().getSuperclass().getDeclaredField(columnName);

        } catch (NoSuchFieldException | SecurityException ignored) {
            try {
                field = persistentClass.getMappedClass().getSuperclass().getDeclaredField(columnName);
            } catch (NoSuchFieldException ignored1) {
            }
        }
        if(Objects.nonNull(field)){
            if (field.isAnnotationPresent(Comment.class)) {
                String comment = field.getAnnotation(Comment.class).value();
                String sqlColumnName = persistentClass.getProperty(columnName).getValue().getColumns().get(0).getText();
                for (Column column : persistentClass.getTable().getColumns()) {
                    if (sqlColumnName.equalsIgnoreCase(column.getName())) {
                        column.setComment(comment);
                        break;
                    }
                }
            }
        }

    }
}
