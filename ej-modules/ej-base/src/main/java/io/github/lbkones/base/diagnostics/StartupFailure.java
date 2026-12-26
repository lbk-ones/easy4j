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
package io.github.lbkones.base.diagnostics;

import io.github.lbkones.common.exception.EasyException;
import lombok.Getter;

/**
 * 标记可由 Spring Boot 在启动失败时展示的 Easy4j 异常。
 * 异常消息说明失败原因，操作建议说明如何恢复。两者只能包含可公开的定位信息，
 * 例如配置键或接口名，不能拼接配置值、连接串、SQL 或底层异常消息。
 * 各模块在校验失败处选择与原异常兼容的类型，分析时无需再次访问环境或创建客户端。
 */
public interface StartupFailure {

    /**
     * 返回本次启动失败的修复建议，不读取已经关闭的应用上下文。
     *
     * @return 可直接展示的操作步骤
     */
    String getAction();

    /**
     * 表示无法用于启动的参数，保留调用方对参数异常的捕获约定。
     */
    @Getter
    final class InvalidArgument extends IllegalArgumentException implements StartupFailure {
        private final String action;

        /**
         * 记录参数校验失败时可以公开的原因和建议。
         *
         * @param description 不含配置值的失败说明
         * @param action 修复步骤
         */
        public InvalidArgument(String description, String action) {
            super(description);
            this.action = action;
        }

        /**
         * 包装解析器异常，保留原始原因供调试，诊断正文不展开异常链。
         *
         * @param description 不含配置值的失败说明
         * @param action 修复步骤
         * @param cause 原始解析异常
         */
        public InvalidArgument(String description, String action, Throwable cause) {
            super(description, cause);
            this.action = action;
        }
    }

    /**
     * 表示启动依赖或注册状态不满足要求，保留调用方对状态异常的捕获约定。
     */
    @Getter
    final class InvalidState extends IllegalStateException implements StartupFailure {
        private final String action;

        /**
         * 记录不满足启动条件的状态。
         *
         * @param description 可公开的失败说明
         * @param action 修复步骤
         */
        public InvalidState(String description, String action) {
            super(description);
            this.action = action;
        }

        /**
         * 记录启动依赖失败的原因，保留原始异常供资源清理和调试。
         *
         * @param description 可公开的失败说明
         * @param action 修复步骤
         * @param cause 原始异常
         */
        public InvalidState(String description, String action, Throwable cause) {
            super(description, cause);
            this.action = action;
        }
    }

    /**
     * 为原来抛出 EasyException 的属性校验提供启动诊断，不影响其他业务异常。
     */
    @Getter
    final class InvalidProperty extends EasyException implements StartupFailure {
        private final String action;

        /**
         * 记录必填项缺失或配置选项不受支持时的修复建议。
         *
         * @param description 可公开的属性说明
         * @param action 修复步骤
         */
        public InvalidProperty(String description, String action) {
            super(description);
            this.action = action;
        }
    }
}
