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
package io.github.lbkones.common.utils;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnore;
import tools.jackson.core.type.TypeReference;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.utils.json.JacksonUtil;

import java.io.Serial;
import java.util.*;

/**
 * Map工具
 *
 * @author bokun.li
 * @date 2025/6/16
 */
public class EasyMap<K, V> extends HashMap<K, V> implements Map<K, V> {
    @Serial
    private static final long serialVersionUID = 334636121615156130L;

    @JsonIgnore
    private List<K> cacheKeys = ListTs.newArrayList();

    public EasyMap() {
    }

    public EasyMap(Map<K, V> map) {
        super.putAll(map);
    }

    public static <K1, V1> EasyMap<K1, V1> of(Map<K1, V1> map) {
        return new EasyMap<>(map);
    }

    public static <K1, V1> EasyMap<K1, V1> of(K1 key, V1 value) {
        EasyMap<K1, V1> objectObjectEasyMap = new EasyMap<>();
        if (key != null) objectObjectEasyMap.put(key, value);
        return objectObjectEasyMap;
    }

    public static <K1, V1> EasyMap<K1, V1> of(K1 key, V1 value, K1 key2, V1 value2) {
        EasyMap<K1, V1> objectObjectEasyMap = new EasyMap<>();
        if (key != null) objectObjectEasyMap.put(key, value);
        if (key2 != null) objectObjectEasyMap.put(key2, value2);
        return objectObjectEasyMap;
    }

    public static <K1, V1> EasyMap<K1, V1> of(K1 key, V1 value, K1 key2, V1 value2, K1 key3, V1 value3) {
        EasyMap<K1, V1> objectObjectEasyMap = new EasyMap<>();
        if (key != null) objectObjectEasyMap.put(key, value);
        if (key2 != null) objectObjectEasyMap.put(key2, value2);
        if (key3 != null) objectObjectEasyMap.put(key3, value3);
        return objectObjectEasyMap;
    }

    /**
     * 删除指定缓存
     *
     * @author bokun.li
     * @date 2025/6/16
     */
    public void removeCache(List<K> listkeys) {

        for (K object : listkeys) {
            this.remove(object);
        }

    }

    /**
     * 全删除
     *
     * @author bokun.li
     * @date 2025/6/16
     */
    public void removeCache() {
        for (K object : this.cacheKeys) {
            this.remove(object);
        }

    }

    /**
     * 添加要缓存的key
     *
     * @param key
     */
    public void addCacheKey(K key) {
        this.cacheKeys.add(key);
    }

    /**
     * 删除缓存的KEY
     *
     * @param key
     */
    public void removeCacheKey(K key) {
        this.cacheKeys.remove(key);
    }


    /**
     * 清空所有缓存的key
     *
     * @author bokun.li
     * @date 2025/6/16
     */
    public void cleanCacheKey() {
        this.cacheKeys = ListTs.newArrayList();
    }

    /**
     * 当前map是否是空的
     *
     * @return
     */
    @JsonIgnore
    public boolean isNotNull() {
        return !this.keySet().isEmpty();
    }

    @Override
    @JsonIgnore
    public boolean isEmpty() {
        return super.isEmpty();
    }

    /**
     * 兼容put 第一个v没有就put第二个s
     *
     * @param k
     * @param v
     * @param s
     */
    public void put(K k, V v, V s) {
        if (v == null) {
            super.put(k, s);
        } else {
            super.put(k, v);
        }

    }

    /**
     * 当前map是否是空的 如果是空的那么就抛出指定异常
     *
     * @return
     */
    @JsonIgnore
    public void isNullThrow(String code) {
        if (this.keySet().isEmpty()) {
            throw new EasyException(code);
        }
    }

    /**
     * 列出所有缓存的key
     *
     * @return
     */
    public List<K> listKeys() {
        List<K> list = ListTs.newArrayList();
        Set<K> keyss = this.keySet();

        list.addAll(keyss);

        return list;
    }

    /**
     * 转成json
     *
     * @return
     */
    @Override
    public String toString() {
        return JacksonUtil.toJson(this);
    }

    /**
     * 深拷贝
     * 第一次可能有点慢，之后就好了
     *
     * @author bokun.li
     * @date 2025/6/16
     */
    public EasyMap<K, V> deepCopy() {
        return JacksonUtil.toObject(this.toString(), new TypeReference<EasyMap<K, V>>() {
        });
    }

    /**
     * 工厂方法
     *
     * @param <K>
     * @param <V>
     * @return
     */
    public static <K, V> EasyMap<K, V> get() {
        return new EasyMap<>();
    }

    /**
     * 忽略大小写获取
     *
     * @param k
     * @return
     */
    public V getIgnoreKeyCase(K k) {
        if (k instanceof CharSequence) {
            CharSequence k1 = (CharSequence) k;
            V v = get(k1);
            if (v == null) v = get(String.valueOf(k1).toLowerCase());
            if (v == null) v = get(String.valueOf(k1).toUpperCase());
            return v;
        } else {
            return get(k);
        }
    }

    /**
     * 忽略驼峰写获取
     *
     * @param k
     * @param ignoreCase 是否忽略key的大小写
     * @return
     */
    public V getIgnoreCame(K k, boolean ignoreCase) {
        if (k instanceof CharSequence k1) {
            V v = get(k1);
            String underlineCase = StrUtil.toUnderlineCase(k1);
            String camelCase = StrUtil.toCamelCase(k1);
            if (v == null) v = get(underlineCase);
            if (v == null) v = get(camelCase);
            if (ignoreCase && v == null) {
                v = get(underlineCase.toUpperCase());
                if (v == null) v = get(underlineCase.toLowerCase());
                if (v == null) v = get(camelCase.toUpperCase());
                if (v == null) v = get(camelCase.toLowerCase());
            }
            return v;
        } else {
            return get(k);
        }
    }
}
