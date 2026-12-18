package io.github.lbkones.nacosdubbo3;

import java.util.Set;

/**
 * Dubbo 应用收到有效 Nacos 推送并替换属性源后发布的 Spring 事件。
 * 事件只包含合并后变化的键，不携带配置值。监听方应从所属容器的 Environment
 * 重读最终值，其他高优先级配置仍可能覆盖本次变更。
 *
 * @param dataId 发生变化的数据标识
 * @param group 所属配置分组
 * @param keys 合并后新增、删除或变化的键名，包含简写派生键，不可修改
 */
public record NacosConfigChangedEvent(String dataId, String group, Set<String> keys) {

    /**
     * 保存独立快照，避免事件监听者之间通过集合相互影响。
     *
     * @param dataId 数据标识
     * @param group 配置分组
     * @param keys 本次有变化的非空键名集合
     */
    public NacosConfigChangedEvent {
        keys = Set.copyOf(keys);
    }
}
