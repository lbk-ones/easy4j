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
import java.util.List;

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
public class WdList extends Wd<List<?>> implements Serializable {

    @Override
    public WdList of(String placeHolder, List<?> value) {
        return new WdList(placeHolder,value);
    }

    @Override
    public WdList of(List<?> value) {
        return new WdList(value);
    }

    public WdList() {
        super();
    }

    public WdList(String placeHolder, List<?> value) {
        super(placeHolder, value);
    }

    public WdList(List<?> value) {
        super(value);
    }

    public static WdList v(List<?> val){
        return new WdList(val);
    }

    public static WdList v(String prefix, List<?> val){
        return new WdList(prefix,val);
    }

    @Override
    public WdList cloneNew() {
        return new WdList();
    }
}
