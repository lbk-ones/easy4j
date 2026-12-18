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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 这是传参层包装类
 *
 * @param <T>
 */
@Data
@Accessors(chain = true)
public class Access<T> {

    private T param;

    private Iterable<? extends Serializable> primaryKeys;

    private Iterable<T> params;

    private Class<T> clazz;

    private Page<T> page;

    private OperateType operateType;

    private String tableName;

    private List<EasyMap<String,Object>> mapParams;

    private String schema;

    private String sql;

    private IWhere where;

    private IWhere update;

    private SqlWrapper sqlWrapper;

    private boolean skipNullIs;

    private List<Object> args;

    private boolean resultFieldToCame;

    private boolean returnMap = false;

    /**
     * jdbc batch 模式
     */
    private boolean batchMode = false;

    /**
     * 每一批的大小
     */
    private int batchSize = 200;

    private Map<String, Object> extParams = new HashMap<>();

    /**
     * 保存插件在本次调用内共享的附加信息。
     *
     * @param key 插件自定义的键，建议包含插件名
     * @param object 保存的值，允许为空
     */
    public void putParam(String key, Object object) {
        extParams.put(key, object);
    }

    /**
     * 读取插件在准备阶段传入的附加信息。
     *
     * @param key 自定义键
     * @return 未设置时为空
     */
    public Object param(String key) {
        return extParams.get(key);
    }

    /**
     * 保留旧版没有返回值的方法描述符，供已经编译的扩展调用。
     *
     * @param key 插件自定义的键
     * @deprecated 读取扩展值使用 {@link #param(String)}
     */
    @Deprecated
    public void getParam(String key) {
        param(key);
    }

}
