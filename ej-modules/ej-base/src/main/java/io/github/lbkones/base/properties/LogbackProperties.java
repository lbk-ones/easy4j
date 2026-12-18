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
package io.github.lbkones.base.properties;

import lombok.Data;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 定义 ej-log 在日志系统初始化前读取的 Logback 输出配置。
 * 每个应用独立绑定，修改后需重启，文件和编码器的生命周期由 Logback 管理。
 */
@Data
public class LogbackProperties {

    /**
     * 控制台默认使用 Easy4j 文本格式。
     */
    private Format consoleFormat = Format.TEXT;

    /**
     * 日志文件默认使用 Easy4j 文本格式，和控制台独立选择。
     */
    private Format fileFormat = Format.TEXT;

    /**
     * 是否提供默认的主机名日志文件。关闭后仍尊重应用显式配置的日志文件或目录。
     */
    private boolean fileEnabled = true;

    /**
     * Easy4j JSON 中额外收集到 mdc 对象的键名，区分大小写，默认不收集额外字段。
     */
    private Set<String> mdcKeys = new LinkedHashSet<>();

    /**
     * TEXT 保留原来的日志模板，JSON 使用 Easy4j 字段，其余使用 Spring Boot 对应的原生结构化格式。
     */
    public enum Format {
        TEXT, JSON, ECS, GELF, LOGSTASH
    }
}
