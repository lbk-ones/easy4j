package io.github.lbkones.initializr;

import java.util.List;
import java.util.Map;

/**
 * 类路径目录的反序列化模型，仅在初始化阶段填充，发布后各请求只读。
 * 模块、功能和模板分别以标识引用，不需要加载目标工程中的任何类。
 */
final class ProjectCatalog {
    public String version;
    public String boot;
    public Map<String, Starter> starters;
    public Map<String, Feature> features;
    public Map<String, Module> modules;

    /**
     * Starter 配置决定可选范围。已传递引入的模块也用于依赖去重。
     */
    static final class Starter extends Option {
        public List<String> includes = List.of();
        public List<String> features = List.of();
        public List<String> modules = List.of();
        public Map<String, Template> templates;
        public String description;
        public String applicationAnnotation = "io.github.lbkones.base.starter.Easy4JStarter";
        public String variant = "memory";
    }

    /**
     * 模板可以预选功能，最终以用户确认的选择为准。
     */
    static final class Template extends Option {
        public List<String> selected = List.of();
    }

    /**
     * 每一层均可贡献依赖、配置、额外启动注解和文件映射。
     * 文件映射的键为工程相对路径，值为受信任的模板资源名。
     */
    static class Option {
        public String label;
        public String note;
        public String annotation;
        public List<String> dependencies = List.of();
        public Map<String, String> config = Map.of();
        public Map<String, String> files = Map.of();
    }

    /**
     * 同一个功能可按 Starter 的运行方式补充文件和配置，例如数据库与内存实现。
     */
    static final class Feature extends Option {
        public Map<String, Option> variants = Map.of();
    }

    /**
     * 附加模块按 Maven 构件名索引。互斥关系同时用于页面提示和服务端校验。
     */
    static final class Module extends Option {
        public String name;
        public String group;
        public List<String> conflicts = List.of();
    }
}
