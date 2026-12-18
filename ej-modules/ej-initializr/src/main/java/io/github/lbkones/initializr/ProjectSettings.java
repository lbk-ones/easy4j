package io.github.lbkones.initializr;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

/**
 * 将同一份目录键值输出为 Spring Boot 配置。仅处理目录中的点分层级和数字下标，
 * 不读取外部 YAML，不在请求线程间共享序列化器和可变节点。
 */
final class ProjectSettings {

    /**
     * 保留目录声明顺序，数组元素必须从零连续声明，防止意外的空元素改变绑定结果。
     *
     * @param config 完成模板替换的配置
     * @param format 已校验的 yaml 或 properties
     * @return 可直接写入应用资源的配置文本
     * @throws IllegalStateException 目录出现不连续的列表下标或嵌套路径冲突
     */
    static String render(Map<String, String> config, String format) {
        if ("properties".equals(format)) {
            var result = new StringBuilder();
            config.forEach((key, value) -> result.append(key).append('=')
                    .append(value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")).append('\n'));
            return result.toString();
        }
        Map<String, Object> root = MapUtil.newLinkedHashMap();
        config.forEach((key, text) -> {
            String[] path = StrUtil.splitLiteral(key, SP.DOT);
            put(root, path, 0, text);
        });
        var options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        options.setIndicatorIndent(2);
        options.setIndentWithIndicator(true);
        options.setSplitLines(false);
        return new Yaml(options).dump(root);
    }

    /**
     * 逐层填充键路径。列表项可为标量，也可包含下一级对象，如网关路由及其 predicates。
     * 保留地址和环境变量为字符串，只对明确的布尔开关和端口输出原生类型。
     *
     * @param parent 当前层的可写节点
     * @param path 不含空段的配置路径
     * @param depth 当前段的下标
     * @param text 需要写入叶节点的原始文本
     * @throws IllegalStateException 索引有间隙或既有节点无法容纳子节点
     */
    @SuppressWarnings("unchecked")
    private static void put(Map<String, Object> parent, String[] path, int depth, String text) {
        String segment = path[depth];
        int bracket = segment.indexOf('[');
        String key = bracket < 0 ? segment : segment.substring(0, bracket);
        boolean leaf = depth == path.length - 1;
        Object value = text;
        if (!leaf) {
            value = MapUtil.newLinkedHashMap();
        } else if ("true".equals(text) || "false".equals(text)) {
            value = Boolean.valueOf(text);
        } else if (("server-port".equals(key) || "port".equals(key)) && text.matches("-?[0-9]{1,5}")) {
            value = Integer.valueOf(text);
        }

        Object stored;
        if (bracket >= 0) {
            int index = Integer.parseInt(segment.substring(bracket + 1, segment.length() - 1));
            var list = (List<Object>) parent.computeIfAbsent(key, ignored -> ListTs.mutableListOf());
            if (index < 0 || index > list.size()) {
                throw new IllegalStateException("配置列表下标不连续，检查 " + segment);
            }
            if (index == list.size()) {
                list.add(value);
            }
            stored = list.get(index);
        } else {
            parent.putIfAbsent(key, value);
            stored = parent.get(key);
        }
        if (!leaf) {
            if (!(stored instanceof Map)) {
                throw new IllegalStateException("配置路径冲突，检查 " + segment);
            }
            put((Map<String, Object>) stored, path, depth + 1, text);
        }
    }
}
