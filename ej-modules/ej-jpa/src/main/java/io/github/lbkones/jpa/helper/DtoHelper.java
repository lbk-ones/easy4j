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
package io.github.lbkones.jpa.helper;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.jpa.annotations.CopyToNewEntity;
import io.github.lbkones.jpa.annotations.CopyToOldEntity;
import io.github.lbkones.jpa.base.BaseDto;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.lang.reflect.Field;

/**
 * 按 DTO 字段上的新增或修改注解写入 JPA 实体，支持映射到继承的审计字段。
 * 只负责内存转换，不校验业务约束、不保存实体。传入的可变实体由调用方独占。
 */
public class DtoHelper {

    /**
     * 通过 JPA 实体的无参构造器创建实例，再拷贝标有新增注解的非空值。
     *
     * @param dto 已校验的源 DTO
     * @param clazz 目标实体类型，可使用受保护的无参构造器
     * @param <T> 实体类型
     * @return 填好指定字段的新实体
     * @throws EasyException DTO 或目标类型为空
     * @throws IllegalArgumentException 无法构造实体或转换字段
     */
    public static <T> T copyDtoToNewEntity(BaseDto dto, Class<T> clazz) {
        CheckUtils.checkParamNotNull(dto, "dto");
        CheckUtils.checkParamNotNull(clazz, "clazz");
        T entity = ReflectUtil.newInstance(clazz);
        copyFields(dto, entity, true);
        return entity;
    }

    /**
     * 将修改注解标记的非空值写到已有实体。转换失败时前面写入的字段不会自动恢复。
     *
     * @param dto 已校验的源 DTO
     * @param old 待修改的实体
     * @param <T> 实体类型
     * @return 传入的实体本身
     * @throws EasyException DTO 或实体为空
     * @throws IllegalArgumentException 无法访问或转换字段
     */
    public static <T> T copyDtoToOldEntity(BaseDto dto, T old) {
        CheckUtils.checkParamNotNull(dto, "dto");
        CheckUtils.checkParamNotNull(old, "old");
        copyFields(dto, old, false);
        return old;
    }

    /**
     * 仅扫描 DTO 自身声明的字段，目标字段可来自实体父类。
     *
     * @param dto 本次转换的源对象
     * @param entity 目标实体
     * @param creating 新建时只接受新增注解，更新时只接受修改注解
     * @throws IllegalArgumentException 目标字段不存在或值无法转换
     */
    private static void copyFields(BaseDto dto, Object entity, boolean creating) {
        for (Field field : dto.getClass().getDeclaredFields()) {
            String name;
            if (creating) {
                var binding = field.getAnnotation(CopyToNewEntity.class);
                name = binding == null ? null : binding.filed();
            } else {
                var binding = field.getAnnotation(CopyToOldEntity.class);
                name = binding == null ? null : binding.filed();
            }
            if (StrUtil.isEmpty(name)) {
                continue;
            }
            /*
             * DTO 可按生成选项把审计时间暴露成字符串。写入时按实际目标类型转换，
             * 包括映射父类中的 LocalDateTime，空字段保留原值。
             */
            Object value = ReflectUtil.getFieldValue(dto, field);
            if (value != null) {
                ReflectUtil.setFieldValue(entity, name, value);
            }
        }
    }
}
