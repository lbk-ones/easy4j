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
package io.github.lbkones.pure.io;

import java.util.regex.Pattern;

/**
 * 按键值分隔符、列表项和缩进特征推断配置文本的格式。
 * 实例不保存输入，识别结果用于选择后续解析器，内容合法性由解析器验证。
 *
 * @author bokun.li
 * @date 2025/10/22
 */
public class ConfigFormatDetector {

    private static final Pattern YML_KEY_VALUE = Pattern.compile("^\\s*[^:=\\s]+\\s*:\\s+.*$");
    private static final Pattern YML_LIST_ITEM = Pattern.compile("^\\s*-\\s+.*$");
    private static final Pattern PROPERTIES_KEY_VALUE = Pattern.compile("^\\s*[^:=\\s]+\\s*=\\s*.*$");

    /**
     * 创建格式识别工具，保留旧包兼容类的公开构造方式。
     */
    public ConfigFormatDetector() {
    }

    /**
     * 根据有效行推断文本是 properties 还是 YAML。符合两种特征时优先识别为 YAML。
     *
     * @param content 待识别的文本，可为空
     * @return "properties"、"yml" 或 "unknown"，空文本及仅含注释的文本返回 "unknown"
     */
    public static String detect(String content) {
        if (content == null || content.trim().isEmpty()) {
            return "unknown";
        }

        int firstIndent = -1;
        boolean nested = false;
        boolean ymlKeyValue = false;
        boolean propertiesKeyValue = false;
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }

            /*
             * 仅比较 ASCII 空格缩进。列表项可以直接确认 YAML，冒号键值对仍需缩进变化。
             */
            if (YML_LIST_ITEM.matcher(line).matches()) {
                return "yml";
            }
            int indent = leadingSpaces(line);
            if (firstIndent < 0) {
                firstIndent = indent;
            } else if (indent > 0 && indent != firstIndent) {
                nested = true;
            }
            ymlKeyValue |= YML_KEY_VALUE.matcher(line).matches();
            propertiesKeyValue |= PROPERTIES_KEY_VALUE.matcher(line).matches();
        }

        if (ymlKeyValue && nested) {
            return "yml";
        }
        return propertiesKeyValue ? "properties" : "unknown";
    }

    /**
     * 计算行首连续的空格数，遇到制表符或其他字符即结束。
     *
     * @param line 当前有效行
     * @return 行首连续的 ASCII 空格数
     */
    private static int leadingSpaces(String line) {
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') {
            indent++;
        }
        return indent;
    }

    /**
     * 输出三种格式识别结果，供命令行验证。
     *
     * @param args 命令行参数，演示不使用该参数
     */
    public static void main(String[] args) {
        System.out.println(detect("user.name=tom\nuser.age=18"));
        System.out.println(detect("server:\n  port: 10909"));
        System.out.println(detect("hello world"));
    }
}
