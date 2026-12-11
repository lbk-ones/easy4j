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
package io.github.lbkones.pure.tree;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用于表示扁平数据中的一个节点。额外属性按插入顺序保存，节点及其属性由调用方维护。
 *
 * @param <T> 节点标识类型
 */
public class TreeNode<T> {
    private T id;
    private T parentId;
    private CharSequence name;
    private Comparable<?> weight;
    private Map<String, Object> extra;

    /**
     * 创建待填充的节点。
     */
    public TreeNode() {
    }

    /**
     * 创建扁平树节点。
     *
     * @param id 节点标识
     * @param parentId 父节点标识，可为空
     * @param name 显示名称，可为空
     * @param weight 同级权重，可为空
     */
    public TreeNode(T id, T parentId, CharSequence name, Comparable<?> weight) {
        this.id = id;
        this.parentId = parentId;
        this.name = name;
        this.weight = weight;
    }

    /**
     * 读取节点标识。
     *
     * @return 节点标识，可为空
     */
    public T getId() {
        return id;
    }

    /**
     * 设置节点标识。
     *
     * @param value 新的节点标识，可为空
     * @return 当前节点
     */
    public TreeNode<T> setId(T value) {
        id = value;
        return this;
    }

    /**
     * 读取父节点标识。
     *
     * @return 父节点标识，可为空
     */
    public T getParentId() {
        return parentId;
    }

    /**
     * 设置父节点标识。
     *
     * @param value 新的父节点标识，可为空
     * @return 当前节点
     */
    public TreeNode<T> setParentId(T value) {
        parentId = value;
        return this;
    }

    /**
     * 读取显示名称。
     *
     * @return 显示名称，可为空
     */
    public CharSequence getName() {
        return name;
    }

    /**
     * 设置显示名称。
     *
     * @param value 新的显示名称，可为空
     * @return 当前节点
     */
    public TreeNode<T> setName(CharSequence value) {
        name = value;
        return this;
    }

    /**
     * 读取排序权重。
     *
     * @return 排序权重，可为空
     */
    public Comparable<?> getWeight() {
        return weight;
    }

    /**
     * 设置排序权重。
     *
     * @param value 新的排序权重，可为空
     * @return 当前节点
     */
    public TreeNode<T> setWeight(Comparable<?> value) {
        weight = value;
        return this;
    }

    /**
     * 返回附加字段，调用方可以继续写入。
     *
     * @return 独立于其他节点的附加字段映射
     */
    public Map<String, Object> getExtra() {
        if (extra == null) {
            extra = new LinkedHashMap<>();
        }
        return extra;
    }

    /**
     * 读取附加字段的当前存储，在构建过程中避免为无附加字段的节点分配映射。
     *
     * @return 附加字段映射，未使用时返回 null
     */
    Map<String, Object> extraOrNull() {
        return extra;
    }

    /**
     * 替换附加字段并复制映射结构。
     *
     * @param properties 附加字段，为空时清除现有字段
     * @return 当前节点
     */
    public TreeNode<T> setExtra(Map<String, Object> properties) {
        extra = properties == null || properties.isEmpty() ? null : new LinkedHashMap<>(properties);
        return this;
    }
}
