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
package io.github.lbkones.dbaccess.orm.conditions.wd;

import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.Map;

/**
 * 这个类的目的是对条件构造器传进来的值的包装
 * <br/>
 * 可以通过这个类实现对占位符的改写
 * <br/>
 * 比如pg pg是没有隐式转换 那么可以使用  Wd.of("?::INTEGER","1") 这样来包裹 会自动解析成 name = ?::INTEGER
 * <br/>
 * mysql 字符串转时间 Wd.of("CAST(? AS DATETIME)","2024-01-15 10:30:00")
 * <br/>
 *
 * @author bokun.li
 * @since 2.1.4
 */
@EqualsAndHashCode(callSuper = true)
public class WdMap extends Wd<Map<Object,Object>> implements Serializable {

    @Override
    public WdMap of(String placeHolder, Map<Object,Object> value) {
        return new WdMap(placeHolder,value);
    }

    @Override
    public WdMap of(Map<Object,Object> value) {
        return new WdMap(value);
    }

    public WdMap() {
        super();
    }

    public WdMap(String placeHolder, Map<Object,Object> value) {
        super(placeHolder, value);
    }

    public WdMap(Map<Object,Object> value) {
        super(value);
    }


    public static WdMap v(Map<Object,Object> val){
        return new WdMap(val);
    }

    public static WdMap v(String prefix, Map<Object,Object> val){
        return new WdMap(prefix,val);
    }

    @Override
    public WdMap cloneNew() {
        return new WdMap();
    }
}
