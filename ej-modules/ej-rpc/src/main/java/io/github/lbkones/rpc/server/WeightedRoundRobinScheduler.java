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
package io.github.lbkones.rpc.server;

import io.github.lbkones.rpc.utils.Host;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 平滑加权轮询。每次选择时为候选节点累加权重，从得分最高的节点扣除本轮总权重。
 * 得分按主机保存，因此节点内容随心跳刷新时可以延续已有轮询进度。
 */
public class WeightedRoundRobinScheduler {
    private final List<Node> nodes;
    private final Map<Host, Long> scores = new HashMap<>();

    public WeightedRoundRobinScheduler(List<Node> initialNodes) {
        nodes = new ArrayList<>(initialNodes);
    }

    public synchronized Node select() {
        return select(nodes.stream().filter(Node::isEnabled).toList());
    }

    public synchronized Node select(List<Node> candidates) {
        Map<Host, Long> nextScores = new HashMap<>();
        long total = 0;
        long highest = Long.MIN_VALUE;
        Node selected = null;
        for (Node node : candidates) {
            Host host = node.getHost();
            int weight = node.getNodeHeartbeatInfo() == null ? 1 : Math.max(1, node.getNodeHeartbeatInfo().getWeight());
            long score = scores.getOrDefault(host, 0L) + weight;
            nextScores.put(host, score);
            total += weight;
            if (score > highest) {
                highest = score;
                selected = node;
            }
        }
        if (selected != null) {
            nextScores.put(selected.getHost(), highest - total);
        }
        scores.clear();
        scores.putAll(nextScores);
        return selected;
    }

    public synchronized void addNode(Node node) {
        removeNode(node.getHost());
        nodes.add(node);
    }

    public synchronized void removeNode(Host host) {
        nodes.removeIf(node -> node.getHost().equals(host));
        scores.remove(host);
    }

    public synchronized void updateWeight(Host host, int weight) {
        for (Node node : nodes) {
            if (node.getHost().equals(host) && node.getNodeHeartbeatInfo() != null) {
                node.getNodeHeartbeatInfo().setWeight(weight);
            }
        }
    }

    public synchronized void updateHealthy(Host host, boolean healthy) {
        for (Node node : nodes) {
            if (node.getHost().equals(host)) {
                node.setEnabled(healthy);
            }
        }
    }
}
