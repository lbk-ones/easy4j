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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 具有父子链接的树节点。子列表只能通过节点方法调整，共享访问和结构修改由调用方同步。
 * 需要输出为层级数据时，通过 TreeUtil.toMap 展开子节点。
 *
 * @param <T> 节点标识类型
 */
public final class Tree<T> extends TreeNode<T> {
    private final TreeNodeConfig config;
    private Tree<T> parent;
    private List<Tree<T>> children;

    /**
     * 以默认设置创建未挂接节点。
     */
    public Tree() {
        this(new TreeNodeConfig());
    }

    /**
     * 创建使用给定设置的未挂接节点。
     *
     * @param config 非空配置
     */
    public Tree(TreeNodeConfig config) {
        this(config.snapshot(), null, null, null, null);
    }

    /**
     * 使用本次构建共享的配置快照创建节点。
     *
     * @param config 非空配置快照
     * @param id 节点标识，可为空
     * @param parentId 父标识，可为空
     * @param name 显示名称，可为空
     * @param weight 同级权重，可为空
     */
    Tree(TreeNodeConfig config, T id, T parentId, CharSequence name, Comparable<?> weight) {
        super(id, parentId, name, weight);
        this.config = config;
    }

    /**
     * 读取当前父节点。
     *
     * @return 父节点，根节点或未挂接节点返回 null
     */
    public Tree<T> getParent() {
        return parent;
    }

    /**
     * 读取子节点。
     *
     * @return 不可直接修改的实时子节点列表，无子节点时返回空列表
     */
    public List<Tree<T>> getChildren() {
        return children == null ? List.of() : Collections.unmodifiableList(children);
    }

    /**
     * 判断是否具有子节点。
     *
     * @return 存在子节点时返回 true
     */
    public boolean hasChild() {
        return children != null && !children.isEmpty();
    }

    /**
     * 修改节点标识并同步直接子节点的父标识。
     *
     * @param id 新标识，可为空
     * @return 当前节点
     */
    @Override
    public Tree<T> setId(T id) {
        super.setId(id);
        if (children != null) {
            children.forEach(child -> child.setParentId(id));
        }
        return this;
    }

    /**
     * 设置尚未挂接节点的父标识，已挂接节点的标识须与父节点一致。
     *
     * @param id 父标识，可为空
     * @return 当前节点
     * @throws IllegalArgumentException 标识与已挂接父节点不一致时抛出
     */
    @Override
    public Tree<T> setParentId(T id) {
        if (parent != null && !Objects.equals(parent.getId(), id)) {
            throw new IllegalArgumentException("父标识与已挂接父节点不一致");
        }
        super.setParentId(id);
        return this;
    }

    /**
     * 设置节点的显示名称。
     *
     * @param name 名称，可为空
     * @return 当前节点
     */
    @Override
    public Tree<T> setName(CharSequence name) {
        super.setName(name);
        return this;
    }

    /**
     * 设置节点的同级排序权重。
     *
     * @param weight 权重，可为空
     * @return 当前节点
     */
    @Override
    public Tree<T> setWeight(Comparable<?> weight) {
        super.setWeight(weight);
        return this;
    }

    /**
     * 向节点写入附加属性。
     *
     * @param key 非空属性名
     * @param value 属性值，可为空
     */
    public void putExtra(String key, Object value) {
        getExtra().put(Objects.requireNonNull(key), value);
    }

    /**
     * 向当前节点添加子节点，将其从原父节点移动到这里。
     *
     * @param nodes 非空子节点数组，不能包含祖先或当前节点
     * @return 当前节点
     * @throws IllegalArgumentException 尝试形成环时抛出
     */
    @SafeVarargs
    public final Tree<T> addChildren(Tree<T>... nodes) {
        for (Tree<T> child : nodes) {
            checkChild(child);
        }
        for (Tree<T> child : nodes) {
            if (child.parent != this) {
                child.detach();
                attach(child);
            }
        }
        return this;
    }

    /**
     * 替换子列表并同步双向父子关系。相同节点实例重复出现时保留首次出现位置。
     *
     * @param nodes 新子列表，可为空以清除现有链接
     * @return 当前节点
     */
    public Tree<T> setChildren(List<Tree<T>> nodes) {
        List<Tree<T>> replacement = nodes == null ? List.of() : List.copyOf(nodes);
        replacement.forEach(this::checkChild);
        if (children != null) {
            for (Tree<T> child : children) {
                child.parent = null;
            }
            children = null;
        }
        for (Tree<T> child : replacement) {
            if (child.parent != this) {
                child.detach();
                attach(child);
            }
        }
        return this;
    }

    /**
     * 允许复用树构建器的批量挂接逻辑。构建器会统一验证成环和重复标识。
     *
     * @param child 非空子节点
     */
    void attach(Tree<T> child) {
        if (children == null) {
            children = new ArrayList<>(2);
        }
        children.add(child);
        child.parent = this;
        child.setParentId(getId());
    }

    /**
     * 取得当前构建中可用于排序的内部子列表。
     *
     * @return 内部列表，没有子节点时返回 null
     */
    List<Tree<T>> childrenOrNull() {
        return children;
    }

    /**
     * 取得内部共享的映射配置。
     *
     * @return 构建快照
     */
    TreeNodeConfig config() {
        return config;
    }

    /**
     * 从当前父节点解除链接。
     */
    private void detach() {
        if (parent != null) {
            parent.children.remove(this);
            parent = null;
        }
    }

    /**
     * 检查挂接目标是否会形成环。
     *
     * @param child 非空待挂接的节点
     * @throws IllegalArgumentException 子节点等于当前节点或其祖先时抛出
     */
    private void checkChild(Tree<T> child) {
        Objects.requireNonNull(child, "子节点");
        for (Tree<T> ancestor = this; ancestor != null; ancestor = ancestor.parent) {
            if (ancestor == child) {
                throw new IllegalArgumentException("不能把祖先节点挂接为子节点");
            }
        }
    }

    /**
     * 在当前节点和后代中按标识查找。
     *
     * @param id 待查找标识，可为空
     * @return 首个匹配节点，缺失时返回 null
     */
    public Tree<T> getNode(T id) {
        return TreeUtil.getNode(this, id);
    }

    /**
     * 按当前节点起始的先序顺序访问树。
     *
     * @param visitor 非空访问操作，遍历期间不修改节点链接
     */
    public void walk(Consumer<? super Tree<T>> visitor) {
        TreeUtil.walk(this, visitor);
    }

    /**
     * 返回当前树的嵌套映射表示。
     *
     * @return 包含标准字段和扩展字段的独立映射
     */
    public Map<String, Object> toMap() {
        return TreeUtil.toMap(this);
    }
}
