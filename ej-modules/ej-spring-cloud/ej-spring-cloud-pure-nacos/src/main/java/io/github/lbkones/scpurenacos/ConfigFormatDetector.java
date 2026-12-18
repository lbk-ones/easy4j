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
package io.github.lbkones.scpurenacos;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
/**
 * 配置文件识别
 * @author bokun.li
 * @date 2025/10/22
 */
public class ConfigFormatDetector {

    // 匹配yml的键值对分隔符（:后必须有空格，且前面是合法键名）
    private static final Pattern YML_KV_PATTERN = Pattern.compile("^\\s*[^:=\\s]+\\s*:\\s+.*$");
    // 匹配yml的列表项（-后必须有空格，可带缩进）
    private static final Pattern YML_LIST_PATTERN = Pattern.compile("^\\s*-\\s+.*$");
    // 匹配properties的键值对分隔符（=前后可带空格）
    private static final Pattern PROPERTIES_KV_PATTERN = Pattern.compile("^\\s*[^:=\\s]+\\s*=\\s*.*$");

    /**
     * 判断字符串是properties、yml还是未知格式
     *
     * @param content 待判断的配置字符串
     * @return 结果："properties"、"yml" 或 "unknown"
     */
    public static String detect(String content) {
        if (content == null || content.trim().isEmpty()) {
            return "unknown";
        }

        // 按行分割（保留原始缩进）
        String[] lines = content.split("\n");
        List<String> validLines = new ArrayList<>();

        // 过滤注释行（#开头）和空行（仅空白字符）
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue; // 跳过注释和空行
            }
            validLines.add(line); // 保留原始行（含缩进）
        }

        if (validLines.isEmpty()) {
            return "properties"; // 空配置（仅注释）
        }

        // 检测是否符合yml特征
        boolean isYml = checkYmlFeatures(validLines);
        if (isYml) {
            return "yml";
        }

        // 检测是否符合properties特征
        boolean isProperties = checkPropertiesFeatures(validLines);
        if (isProperties) {
            return "properties";
        }

        return "unknown";
    }

    /**
     * 检查是否有yml特有的特征
     */
    private static boolean checkYmlFeatures(List<String> validLines) {
        boolean hasYmlKv = false; // 是否有: 分隔的键值对
        boolean hasYmlList = false; // 是否有- 列表项
        for (String line : validLines) {
            // 检测是否有yml键值对（: 分隔）
            if (YML_KV_PATTERN.matcher(line).matches()) {
                hasYmlKv = true;
            }

            // 检测是否有yml列表项（- 开头）
            if (YML_LIST_PATTERN.matcher(line).matches()) {
                hasYmlList = true;
            }
        }

        // 单层 YAML 也需要识别，不要求出现缩进。
        return hasYmlList || hasYmlKv;
    }

    /**
     * 检查是否有properties特有的特征
     */
    private static boolean checkPropertiesFeatures(List<String> validLines) {
        // 存在=分隔的键值对即判定为properties
        for (String line : validLines) {
            if (PROPERTIES_KV_PATTERN.matcher(line).matches()) {
                return true;
            }
        }
        return false;
    }
}