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
package easy4j.infra.quartz;

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 通用代理Job，不依赖具体业务类，通过反射执行目标方法
 * 简单一点直接兼容获取实例
 * 传入class对象和方法对象 一个方法创建一个代理
 *
 * @author bokun.li
 * @date 2025/10/8
 */
@Slf4j
final class DelegatingJob extends AbstractEasyQzJob {


    public Object getInstance(Class<?> clazz) {
        Object instance = null;
        try {
            if (clazz == null) return instance;
            instance = SpringUtil.getBean(clazz);
            if (null == instance) {
                instance = ReflectUtil.newInstance(clazz);
            }
        } catch (Exception e) {
            instance = ReflectUtil.newInstance(clazz);
        }
        return instance;
    }

    @Override
    public void executeJob(JobExecutionContext context) throws JobExecutionException {
        Object targetClass_ = context.getMergedJobDataMap().get(QzConstant.QUARTZ_JOB_CLASS);
        Object method_ = context.getMergedJobDataMap().get(QzConstant.QUARTZ_JOB_CLASS_METHOD);
        if (null != targetClass_ && method_ != null) {
            String targetClassName = targetClass_.toString();
            String methodName = method_.toString();
            Class<?> targetClass;
            try {
                targetClass = Class.forName(targetClassName);
            } catch (ClassNotFoundException e) {
                log.error("the targetClass is not found :" + targetClassName);
                return;
            }
            Method method = ReflectUtil.getMethod(targetClass, methodName,JobExecutionContext.class);
            if (method == null) return;
            Object targetObject = getInstance(targetClass);
            if (null == targetObject) return;
            try {
                method.invoke(targetObject, context);
            } catch (IllegalAccessException | InvocationTargetException e) {
                log.error("the targetClass method invoke error :" + e.getMessage());

            }
        }
    }
}
