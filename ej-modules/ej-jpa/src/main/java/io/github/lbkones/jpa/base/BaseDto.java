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
package io.github.lbkones.jpa.base;


import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.jpa.annotations.AllowCopy;
import io.github.lbkones.jpa.annotations.FieldDesc;
import io.github.lbkones.jpa.annotations.MapJsonToField;
import io.github.lbkones.jpa.constant.Constant;
import io.github.lbkones.jpa.helper.DtoHelper;
import io.github.lbkones.jpa.helper.StringTrimHelper;
import io.github.lbkones.jpa.page.SortDto;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import jakarta.persistence.Id;
import jakarta.persistence.Version;

import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 提供 JPA 查询分页和实体映射入口。子类用可空字段区分未提交的值与显式赋值。
 *
 * @author bokun.li
 */
@Slf4j
@Data
public abstract class BaseDto implements Serializable {

    // 查询值
    @Schema(description = "界面搜索的key")
    private String searchKey;

    // 主键
    @Id
    @Schema(description = "主键")
    private String id;

    // 排序字段
    @Schema(description = "排序字段集合")
    private List<SortDto> sortDtoList;

    @Schema(description = "数据状态值 -1已删除 0禁用 1启用 2禁用和启用 3全部")
    private int recordStatus = 4;

    @Schema(description = "每页多少条记录")
    private Integer pageSize = Constant.PAGE_SIZE;

    @Schema(description = "页码 从0开始")
    private Integer pageNo = Constant.PAGE_NUMBER;

    @Version
    @Schema(description = "乐观锁")
    private int version;

    public void trim() throws EasyException {
        try {
            StringTrimHelper.trim(this);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            throw new EasyException(e.getMessage());
        }
    }

    /**
     * 按新增注解创建实体。调用方应先完成业务校验。
     *
     * @param clazz 具有无参构造器的目标实体类型
     * @param <T> 实体类型
     * @return 只写入指定非空字段的新实例
     * @throws EasyException 目标类型为空
     * @throws IllegalArgumentException 构造或字段转换失败
     */
    public <T> T toNewEntity(Class<T> clazz) {
        return DtoHelper.copyDtoToNewEntity(this, clazz);
    }

    /**
     * 按修改注解更新实体。调用方应先完成业务校验，空值不覆盖已有字段。
     *
     * @param old 调用方持有的可变实体
     * @param <T> 实体类型
     * @return 修改后的原实例
     * @throws EasyException 目标实体为空
     * @throws IllegalArgumentException 字段转换失败
     */
    public <T> T toModifyEntity(T old) {
        return DtoHelper.copyDtoToOldEntity(this, old);
    }

    public abstract void toNewEntityValidate() throws EasyException;


    public boolean checkIsModify(int o1, int o2) {
        return o1 != o2;
    }


    /**
     * jpa的动态跟新有点傻 所以单独处理一下 类似动态更新 将某些被选中的字段拷贝到 modal 实体里面 为空的就不拷贝了
     * 在字段上面加 @AllowCopy 注解（可以加到父类的字段上面去） 标识这个字段可以被拷贝到其他对象里头
     * 和上面那个 toNewEntity 有点相像 但是这个要高级那么一丢丢
     * 通过实体字段别名注解配置映射  可以把当前dto的这个字段的值 赋值到 另外一个对象的另外一个属性上面去
     * ！！！ 为空的属性不会被拷贝  ！！！
     *
     * @param toObj
     */
    public void copyPickPropertyToOtherObjToUpdate(Object toObj) {
        copyPickPropertyByAnnotation(toObj, AllowCopy.class);
    }

    public void copyPickPropertyByAnnotation(Object toObj, Class<? extends Annotation> annotation) {
        if (Objects.isNull(toObj)) {
            return;
        }
        Object obj = this;
        Field[] fields = ReflectUtil.getFields(obj.getClass());
        for (Field field : fields) {
            if (field.isAnnotationPresent(annotation)) {
                String fieldName = ReflectUtil.getFieldName(field);
                Object fieldValue = ReflectUtil.getFieldValue(obj, field);
                if (Objects.nonNull(fieldValue)) {
                    Field objField = ReflectUtil.getField(toObj.getClass(), fieldName);
                    if (Objects.nonNull(objField)) {
                        ReflectUtil.setFieldValue(toObj, objField, fieldValue);
                    }
                }
            }
        }
    }

    /**
     * 获取字段描述信息
     *
     * @author bokun.li
     * @date 2023/6/1
     */
    public Map<String, String> GetFieldDesc() {
        Object obj = this;
        Map<String, String> hashMap = MapUtil.newHashMap();
        Field[] fields = ReflectUtil.getFields(obj.getClass());
        for (Field field : fields) {
            if (field.isAnnotationPresent(FieldDesc.class)) {
                FieldDesc annotation = field.getAnnotation(FieldDesc.class);
                String fieldName = ReflectUtil.getFieldName(field);
                String value = annotation.value();
                hashMap.put(fieldName, value);
            }
        }
        return hashMap;
    }

//	public String checkId() throws EasyException{
//		if (StrUtil.isBlank(this.id)) {
//			throw new EasyException("id不能为空");
//		}
//		return this.id;
//	}

    /**
     * 从json里面 去映射字段到obj 处理一些第三方映射性的东西
     *
     * @author bokun.li
     * @date 2023/6/26
     */
    public void mapJsonToField(Object obj, String jsonObject) {
        if (Objects.isNull(jsonObject) || Objects.isNull(obj) || JacksonUtil.isValidJson(jsonObject)) {
            return;
        }
        Map<String, Object> map = JacksonUtil.toMap(jsonObject, String.class, Object.class);
        try {
            Field[] fields = ReflectUtil.getFields(obj.getClass());
            String name = obj.getClass().getName();
            if (fields.length == 0 || name.equals("java.lang.Object")) {
                return;
            }
            for (Field field : fields) {
                try {
                    if (field.isAnnotationPresent(MapJsonToField.class)) {
                        MapJsonToField annotation = field.getAnnotation(MapJsonToField.class);
                        String[] value = annotation.value();
                        // 遍历
                        for (String jsonName : value) {
                            String jsonValue = Convert.toStr(map.get(jsonName));
                            if (StrUtil.isNotBlank(jsonValue)) {
                                // 会自动转换类型 good
                                ReflectUtil.setFieldValue(obj, field, jsonValue);
                                // 按顺序找 找到就不继续遍历了
                                break;
                            }
                        }
                    }
                } catch (Exception e) {
                    log.error("字段解析错误", e);
                }

            }
        } catch (Exception e) {
            log.error("JSON解析错误---", e);
        }
    }
}
