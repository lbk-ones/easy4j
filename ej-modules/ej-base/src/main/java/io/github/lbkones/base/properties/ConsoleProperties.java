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

/**
 * 内嵌控制台的访问和展示配置，由 Easy4j 按应用绑定。
 */
@Data
public class ConsoleProperties {
    private boolean enabled = false;
    private String username;
    private String password;
    private int maxPageSize = 200;
    private Appearance appearance = new Appearance();

    /**
     * 控制台顶部和首页的纯文本文案。保留现有默认文案，空字符串用于隐藏对应文字。
     */
    @Data
    public static class Appearance {
        private String brandName = "Easy4j";
        private String brandSubtitle = "运维工作台";
        private String homeEyebrow = "EASY4J CONSOLE";
        private String homeTitle = "运维工作台";
        private String homeDescription = "应用运行状态与开发工具，一处掌握。";
        private String footerText = "";
    }
}
