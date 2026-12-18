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
package io.github.lbkones.common.utils.json;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.lbkones.pure.time.DatePattern;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigInteger;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 统一 JSON、XML 和 RPC 的日期格式及 JSON 数值规则。
 * 构建器仅在初始化阶段使用，调用方构建后共享各自的不可变映射器。
 */
public final class JacksonFormats {

    /**
     * 通过静态方法创建或配置构建器。
     */
    private JacksonFormats() {
    }

    /**
     * 配置 Jackson 3 内置时间类型和传统日期，按秒读写本地时间。
     *
     * @param builder 尚未构建的 JSON 或 XML 映射器配置
     */
    public static void configureDates(MapperBuilder<?, ?> builder) {
        builder.defaultDateFormat(new SimpleDateFormat(DatePattern.NORM_DATETIME_PATTERN))
                .withConfigOverride(LocalDateTime.class,
                        config -> config.setFormat(JsonFormat.Value.forPattern(DatePattern.NORM_DATETIME_PATTERN)))
                .withConfigOverride(LocalDate.class,
                        config -> config.setFormat(JsonFormat.Value.forPattern(DatePattern.NORM_DATE_PATTERN)))
                .withConfigOverride(LocalTime.class,
                        config -> config.setFormat(JsonFormat.Value.forPattern("HH:mm:ss")));
    }

    /**
     * 创建独立的 JSON 构建器。空属性和二进制编码由各协议决定。
     *
     * @return 已配置时间、长整数和十进制输出的构建器
     */
    public static JsonMapper.Builder jsonBuilder() {
        /*
         * 以字符串发送可能超出 JavaScript 安全范围的整数。小数仍写为 JSON 数字，
         * 避免转换为浮点或科学计数法时改变金额精度。
         */
        var numbers = new SimpleModule("easy4j-numbers")
                .addSerializer(long.class, ToStringSerializer.instance)
                .addSerializer(Long.class, ToStringSerializer.instance)
                .addSerializer(BigInteger.class, ToStringSerializer.instance);
        var builder = JsonMapper.builder()
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
                .addModule(numbers);
        configureDates(builder);
        return builder;
    }
}
