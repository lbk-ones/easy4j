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

import java.util.Objects;

/**
 * 配置树的展开深度和映射输出字段。构建时读取配置快照，调用方可在构建结束后继续修改配置。
 */
public final class TreeNodeConfig {
    private String idKey = "id";
    private String parentIdKey = "parentId";
    private String nameKey = "name";
    private String weightKey = "weight";
    private String childrenKey = "children";
    private Integer deep;

    /**
     * 使用默认字段名且不限深度。
     */
    public TreeNodeConfig() {
    }

    /**
     * 取得映射输出中标识的字段名。
     *
     * @return 标识字段名
     */
    public String getIdKey() {
        return idKey;
    }

    /**
     * 指定映射输出中标识的字段名。
     *
     * @param name 非空字段名
     * @return 当前配置
     */
    public TreeNodeConfig setIdKey(String name) {
        idKey = Objects.requireNonNull(name, "字段名");
        return this;
    }

    /**
     * 取得映射输出中父标识的字段名。
     *
     * @return 父标识字段名
     */
    public String getParentIdKey() {
        return parentIdKey;
    }

    /**
     * 指定映射输出中父标识的字段名。
     *
     * @param name 非空字段名
     * @return 当前配置
     */
    public TreeNodeConfig setParentIdKey(String name) {
        parentIdKey = Objects.requireNonNull(name, "字段名");
        return this;
    }

    /**
     * 取得映射输出中名称的字段名。
     *
     * @return 名称字段名
     */
    public String getNameKey() {
        return nameKey;
    }

    /**
     * 指定映射输出中名称的字段名。
     *
     * @param name 非空字段名
     * @return 当前配置
     */
    public TreeNodeConfig setNameKey(String name) {
        nameKey = Objects.requireNonNull(name, "字段名");
        return this;
    }

    /**
     * 取得映射输出中权重的字段名。
     *
     * @return 权重字段名
     */
    public String getWeightKey() {
        return weightKey;
    }

    /**
     * 指定映射输出中权重的字段名。
     *
     * @param name 非空字段名
     * @return 当前配置
     */
    public TreeNodeConfig setWeightKey(String name) {
        weightKey = Objects.requireNonNull(name, "字段名");
        return this;
    }

    /**
     * 取得映射输出中子节点的字段名。
     *
     * @return 子节点字段名
     */
    public String getChildrenKey() {
        return childrenKey;
    }

    /**
     * 指定映射输出中子节点的字段名。
     *
     * @param name 非空字段名
     * @return 当前配置
     */
    public TreeNodeConfig setChildrenKey(String name) {
        childrenKey = Objects.requireNonNull(name, "字段名");
        return this;
    }

    /**
     * 获取构建的最大深度。
     *
     * @return 相对虚拟根节点的最大层级，为空时不限
     */
    public Integer getDeep() {
        return deep;
    }

    /**
     * 设置最大深度，虚拟根节点的深度为零。
     *
     * @param deep 非负深度，可为空以解除限制
     * @return 当前配置
     * @throws IllegalArgumentException 深度为负数时抛出
     */
    public TreeNodeConfig setDeep(Integer deep) {
        if (deep != null && deep < 0) {
            throw new IllegalArgumentException("树深度不能为负数");
        }
        this.deep = deep;
        return this;
    }

    /**
     * 复制配置，供同一次构建产生的节点共享。
     *
     * @return 独立的配置副本
     */
    TreeNodeConfig snapshot() {
        return new TreeNodeConfig()
                .setIdKey(idKey).setParentIdKey(parentIdKey).setNameKey(nameKey)
                .setWeightKey(weightKey).setChildrenKey(childrenKey).setDeep(deep);
    }
}
