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
public class WdLong extends Wd<Long> implements Serializable {

    @Override
    public WdLong of(String placeHolder, Long value) {
        return new WdLong(placeHolder,value);
    }

    @Override
    public WdLong of(Long value) {
        return new WdLong(value);
    }

    public WdLong() {
        super();
    }

    public WdLong(String placeHolder, Long value) {
        super(placeHolder, value);
    }

    public WdLong(Long value) {
        super(value);
    }


    public static WdLong v(Long val){
        return new WdLong(val);
    }

    public static WdLong v(String prefix, Long val){
        return new WdLong(prefix,val);
    }

    @Override
    public WdLong cloneNew() {
        return new WdLong();
    }
}
