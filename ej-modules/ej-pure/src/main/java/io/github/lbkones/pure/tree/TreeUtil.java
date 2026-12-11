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

import io.github.lbkones.pure.collection.MapUtil;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 将扁平节点构建为树，并提供查询、遍历、筛选和映射输出。
 * 建树使用标识索引和迭代式挂接，排序限定在同级节点，深树处理不占用递归调用栈。
 * 节点对象由调用方管理，构建和遍历期间由调用方同步对输入及树结构的修改。
 */
public final class TreeUtil {
    private static final TreeNodeConfig DEFAULT_CONFIG = new TreeNodeConfig();

    /**
     * 通过静态方法操作树。
     */
    private TreeUtil() {
    }

    /**
     * 将扁平节点转换为以父标识零为根的整数标识森林。
     *
     * @param nodes 非空扁平节点集合
     * @return 根节点列表，无可达节点时返回空列表
     */
    public static List<Tree<Integer>> build(Collection<? extends TreeNode<Integer>> nodes) {
        return build(nodes, 0);
    }

    /**
     * 将与给定根标识相连的节点构建成森林。
     *
     * @param nodes 非空扁平节点集合
     * @param rootId 虚拟根标识，可为空
     * @param <T> 节点标识类型
     * @return 虚拟根的只读子列表
     */
    public static <T> List<Tree<T>> build(Collection<? extends TreeNode<T>> nodes, T rootId) {
        return buildSingle(nodes, rootId).getChildren();
    }

    /**
     * 构造以零为标识的虚拟根节点。
     *
     * @param nodes 非空扁平节点集合
     * @return 带森林子列表的虚拟根
     */
    public static Tree<Integer> buildSingle(Collection<? extends TreeNode<Integer>> nodes) {
        return buildSingle(nodes, 0);
    }

    /**
     * 按扁平节点的标识及父标识建立父子关系，并保留扩展字段。
     *
     * @param nodes 非空扁平节点集合，元素和元素标识均必须非空
     * @param rootId 虚拟根标识，可为空
     * @param <T> 节点标识类型
     * @return 带森林子列表的虚拟根
     */
    public static <T> Tree<T> buildSingle(Collection<? extends TreeNode<T>> nodes, T rootId) {
        return buildSingle(nodes, rootId, DEFAULT_CONFIG, (node, result) -> {
            result.setId(node.getId()).setParentId(node.getParentId()).setName(node.getName()).setWeight(node.getWeight());
            result.setExtra(node.extraOrNull());
        });
    }

    /**
     * 通过解析函数将业务对象转换成树节点，返回森林。
     *
     * @param source 非空数据集合
     * @param rootId 虚拟根标识，可为空
     * @param parser 非空解析函数，只填充节点数据
     * @param <S> 输入对象类型
     * @param <T> 节点标识类型
     * @return 虚拟根的只读子列表
     */
    public static <S, T> List<Tree<T>> build(
            Collection<S> source, T rootId, BiConsumer<? super S, Tree<T>> parser) {
        return build(source, rootId, DEFAULT_CONFIG, parser);
    }

    /**
     * 按配置和解析函数将业务对象转换成森林。
     *
     * @param source 非空数据集合
     * @param rootId 虚拟根标识，可为空
     * @param config 非空树配置
     * @param parser 非空解析函数，只填充节点数据
     * @param <S> 输入对象类型
     * @param <T> 节点标识类型
     * @return 虚拟根的只读子列表
     */
    public static <S, T> List<Tree<T>> build(
            Collection<S> source, T rootId, TreeNodeConfig config, BiConsumer<? super S, Tree<T>> parser) {
        return buildSingle(source, rootId, config, parser).getChildren();
    }

    /**
     * 通过解析函数把多个业务对象挂接到一个虚拟根。
     *
     * @param source 非空数据集合
     * @param rootId 虚拟根标识，可为空
     * @param parser 非空解析函数，只填充节点数据
     * @param <S> 输入对象类型
     * @param <T> 节点标识类型
     * @return 带森林子列表的虚拟根
     */
    public static <S, T> Tree<T> buildSingle(
            Collection<S> source, T rootId, BiConsumer<? super S, Tree<T>> parser) {
        return buildSingle(source, rootId, DEFAULT_CONFIG, parser);
    }

    /**
     * 构造带虚拟根的树，按权重稳定排列同级节点并按配置限制深度。
     * 缺少父节点的分支不会发布到结果，重复标识和任何连通分量中的环会被拒绝。
     *
     * @param source 非空数据集合，其元素按迭代顺序解析
     * @param rootId 虚拟根标识，可为空，不能与任何输入标识重复
     * @param config 非空配置，构建时读取一次快照
     * @param parser 非空解析函数，必须设置唯一的非空标识
     * @param <S> 输入对象类型
     * @param <T> 节点标识类型
     * @return 带森林子列表的虚拟根
     * @throws IllegalArgumentException 发现重复标识、成环或解析函数修改了树结构时抛出
     */
    public static <S, T> Tree<T> buildSingle(
            Collection<S> source, T rootId, TreeNodeConfig config, BiConsumer<? super S, Tree<T>> parser) {
        Objects.requireNonNull(parser, "节点解析函数");
        TreeNodeConfig snapshot = config == DEFAULT_CONFIG ? DEFAULT_CONFIG : config.snapshot();
        Tree<T> root = new Tree<>(snapshot, rootId, null, null, null);
        Map<T, Tree<T>> index = MapUtil.newLinkedHashMapWithExpectedSize(source.size());
        boolean sort = false;
        for (S item : source) {
            Tree<T> node = new Tree<>(snapshot, null, null, null, null);
            parser.accept(item, node);
            T id = Objects.requireNonNull(node.getId(), "节点标识");
            if (Objects.equals(rootId, id) || index.putIfAbsent(id, node) != null) {
                throw new IllegalArgumentException("重复节点标识 " + id);
            }
            if (node.hasChild() || node.getParent() != null) {
                throw new IllegalArgumentException("解析函数只能设置节点数据");
            }
            sort |= node.getWeight() != null;
        }

        /*
         * 每个节点只有一个父节点；从所有无父节点的分支出发仍无法访问的节点必定连接到环。
         * 孤立分支参加完整性校验，但不挂接到虚拟根。
         */
        ArrayDeque<Tree<T>> components = new ArrayDeque<>();
        components.add(root);
        for (Tree<T> node : index.values()) {
            Tree<T> parent = Objects.equals(rootId, node.getParentId()) ? root : index.get(node.getParentId());
            if (parent == null) {
                components.add(node);
            } else {
                parent.attach(node);
            }
        }

        int visited = 0;
        while (!components.isEmpty()) {
            Tree<T> node = components.removeLast();
            if (node != root) {
                visited++;
            }
            List<Tree<T>> children = node.childrenOrNull();
            if (children != null && !children.isEmpty()) {
                if (sort && children.size() > 1) {
                    children.sort(TreeUtil::compareWeights);
                }
                components.addAll(children);
            }
        }
        if (visited != index.size()) {
            throw new IllegalArgumentException("输入节点的父子关系中存在环");
        }
        if (snapshot.getDeep() != null) {
            trimDepth(root, snapshot.getDeep());
        }
        return root;
    }

    /**
     * 使用业务对象原有的类型设置子节点列表。可到达节点都会调用一次设置函数，叶节点使用空列表。
     *
     * @param source 非空数据集合
     * @param rootId 虚拟根标识，可为空
     * @param id 非空节点标识提取函数
     * @param parentId 非空父标识提取函数
     * @param children 非空子列表设置函数
     * @param <S> 业务对象类型
     * @param <T> 标识类型
     * @return 第一层业务对象
     */
    public static <S, T> List<S> build(
            Collection<S> source, T rootId, Function<? super S, ? extends T> id,
            Function<? super S, ? extends T> parentId, BiConsumer<? super S, List<S>> children) {
        Objects.requireNonNull(children, "子列表设置函数");
        Map<T, S> objects = MapUtil.newHashMapWithExpectedSize(source.size());
        Tree<T> root = buildSingle(source, rootId, (item, node) -> {
            T nodeId = id.apply(item);
            node.setId(nodeId).setParentId(parentId.apply(item));
            objects.put(nodeId, item);
        });
        walk(root, node -> {
            if (node != root) {
                List<S> descendants = new ArrayList<>(node.getChildren().size());
                node.getChildren().forEach(child -> descendants.add(objects.get(child.getId())));
                children.accept(objects.get(node.getId()), descendants);
            }
        });
        List<S> result = new ArrayList<>(root.getChildren().size());
        root.getChildren().forEach(node -> result.add(objects.get(node.getId())));
        return result;
    }

    /**
     * 按自然权重比较同级节点，空权重排在非空权重之前。
     *
     * @param left 非空左节点
     * @param right 非空右节点
     * @return 同级顺序
     */
    @SuppressWarnings("unchecked")
    private static int compareWeights(Tree<?> left, Tree<?> right) {
        Comparable<?> first = left.getWeight();
        Comparable<?> second = right.getWeight();
        if (first == second) {
            return 0;
        }
        if (first == null || second == null) {
            return first == null ? -1 : 1;
        }
        return ((Comparable<Object>) first).compareTo(second);
    }

    /**
     * 按层截断树，保留边界节点并清理其子链接。
     *
     * @param root 非空虚拟根
     * @param maxDepth 非负最大深度
     * @param <T> 节点标识类型
     */
    private static <T> void trimDepth(Tree<T> root, int maxDepth) {
        ArrayDeque<Tree<T>> layer = new ArrayDeque<>();
        layer.add(root);
        for (int depth = 0; !layer.isEmpty() && depth < maxDepth; depth++) {
            for (int size = layer.size(); size > 0; size--) {
                layer.addAll(layer.removeFirst().getChildren());
            }
        }
        layer.forEach(node -> node.setChildren(null));
    }

    /**
     * 创建只有标识的独立树节点。
     *
     * @param id 节点标识，可为空
     * @param <T> 标识类型
     * @return 未挂接的节点
     */
    public static <T> Tree<T> createEmptyNode(T id) {
        return new Tree<>(DEFAULT_CONFIG, id, null, null, null);
    }

    /**
     * 从根开始先序查找给定标识。
     *
     * @param root 起始节点，可为空
     * @param id 目标标识，可为空
     * @param <T> 标识类型
     * @return 首个匹配节点，缺失时返回 null
     */
    public static <T> Tree<T> getNode(Tree<T> root, T id) {
        if (root == null) {
            return null;
        }
        ArrayDeque<Tree<T>> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            Tree<T> node = pending.pop();
            if (Objects.equals(node.getId(), id)) {
                return node;
            }
            pushChildren(pending, node);
        }
        return null;
    }

    /**
     * 按先序遍历节点，兄弟节点维持现有顺序。
     *
     * @param root 起始节点，可为空
     * @param visitor 非空访问操作，遍历期间不得改变节点链接
     * @param <T> 标识类型
     */
    public static <T> void walk(Tree<T> root, Consumer<? super Tree<T>> visitor) {
        Objects.requireNonNull(visitor, "树访问操作");
        if (root == null) {
            return;
        }
        ArrayDeque<Tree<T>> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            Tree<T> node = pending.pop();
            visitor.accept(node);
            pushChildren(pending, node);
        }
    }

    /**
     * 逆序入栈以保持子节点在遍历时的正序。
     *
     * @param pending 遍历工作栈
     * @param node 当前节点
     * @param <T> 标识类型
     */
    private static <T> void pushChildren(ArrayDeque<Tree<T>> pending, Tree<T> node) {
        List<Tree<T>> children = node.childrenOrNull();
        if (children != null) {
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.push(children.get(index));
            }
        }
    }

    /**
     * 按先序收集节点引用，包含起始节点。
     *
     * @param root 起始节点，可为空
     * @param <T> 标识类型
     * @return 新的节点列表
     */
    public static <T> List<Tree<T>> flatten(Tree<T> root) {
        List<Tree<T>> result = new ArrayList<>();
        walk(root, result::add);
        return result;
    }

    /**
     * 从当前节点沿父链接收集标识，顺序从近到远。
     *
     * @param node 起始节点，可为空
     * @param includeSelf 是否包含起始节点
     * @param <T> 标识类型
     * @return 节点标识列表
     */
    public static <T> List<T> getParentsId(Tree<T> node, boolean includeSelf) {
        return ancestors(node, includeSelf, Tree::getId);
    }

    /**
     * 从当前节点沿父链接收集名称，顺序从近到远。
     *
     * @param node 起始节点，可为空
     * @param includeSelf 是否包含起始节点
     * @param <T> 标识类型
     * @return 节点名称列表，可含空名称
     */
    public static <T> List<CharSequence> getParentsName(Tree<T> node, boolean includeSelf) {
        return ancestors(node, includeSelf, Tree::getName);
    }

    /**
     * 按映射函数收集父链信息。
     *
     * @param node 起始节点，可为空
     * @param includeSelf 是否包含起始节点
     * @param mapper 非空提取函数
     * @param <T> 标识类型
     * @param <R> 输出类型
     * @return 父链信息列表
     */
    private static <T, R> List<R> ancestors(Tree<T> node, boolean includeSelf, Function<Tree<T>, R> mapper) {
        List<R> result = new ArrayList<>();
        Tree<T> start = includeSelf || node == null ? node : node.getParent();
        for (Tree<T> current = start; current != null; current = current.getParent()) {
            result.add(mapper.apply(current));
        }
        return result;
    }

    /**
     * 复制满足条件的节点及连接到根的路径，空结果返回 null。
     *
     * @param root 起始节点，可为空
     * @param condition 非空筛选条件
     * @param <T> 标识类型
     * @return 独立的筛选后树，扩展属性值对象沿用原值
     */
    public static <T> Tree<T> filter(Tree<T> root, Predicate<? super Tree<T>> condition) {
        Objects.requireNonNull(condition, "节点筛选条件");
        List<Tree<T>> nodes = flatten(root);
        Map<Tree<T>, Tree<T>> copies = new IdentityHashMap<>();
        for (int index = nodes.size() - 1; index >= 0; index--) {
            Tree<T> source = nodes.get(index);
            Tree<T> copy = condition.test(source) ? copyNode(source) : null;
            for (Tree<T> child : source.getChildren()) {
                Tree<T> childCopy = copies.remove(child);
                if (childCopy != null) {
                    if (copy == null) {
                        copy = copyNode(source);
                    }
                    copy.attach(childCopy);
                }
            }
            if (copy != null) {
                copies.put(source, copy);
            }
        }
        return copies.get(root);
    }

    /**
     * 复制树结构和扩展属性映射，保留属性值引用。
     *
     * @param root 起始节点，可为空
     * @param <T> 标识类型
     * @return 独立树结构，源为空时返回 null
     */
    public static <T> Tree<T> cloneTree(Tree<T> root) {
        return filter(root, node -> true);
    }

    /**
     * 复制单个未挂接节点的数据。
     *
     * @param source 非空源节点
     * @param <T> 标识类型
     * @return 独立节点副本
     */
    private static <T> Tree<T> copyNode(Tree<T> source) {
        Tree<T> copy = new Tree<>(source.config(), source.getId(), source.getParentId(), source.getName(), source.getWeight());
        copy.setExtra(source.extraOrNull());
        return copy;
    }

    /**
     * 将树展开成嵌套映射，以配置字段名输出节点信息。
     *
     * @param root 非空起始节点
     * @param <T> 标识类型
     * @return 嵌套有序映射，标准节点字段优先于同名扩展字段
     */
    public static <T> Map<String, Object> toMap(Tree<T> root) {
        List<Tree<T>> nodes = flatten(Objects.requireNonNull(root, "根节点"));
        Map<Tree<T>, Map<String, Object>> mapped = new IdentityHashMap<>();
        for (int index = nodes.size() - 1; index >= 0; index--) {
            Tree<T> node = nodes.get(index);
            TreeNodeConfig config = node.config();
            Map<String, Object> fields = new LinkedHashMap<>();
            if (node.extraOrNull() != null) {
                fields.putAll(node.extraOrNull());
            }
            fields.put(config.getIdKey(), node.getId());
            fields.put(config.getParentIdKey(), node.getParentId());
            fields.put(config.getNameKey(), node.getName());
            fields.put(config.getWeightKey(), node.getWeight());
            List<Map<String, Object>> children = new ArrayList<>(node.getChildren().size());
            node.getChildren().forEach(child -> children.add(mapped.remove(child)));
            fields.put(config.getChildrenKey(), children);
            mapped.put(node, fields);
        }
        return mapped.get(root);
    }
}
