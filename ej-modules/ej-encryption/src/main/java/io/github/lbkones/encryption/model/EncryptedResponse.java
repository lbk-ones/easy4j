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
package io.github.lbkones.encryption.model;

import io.github.lbkones.common.utils.json.JacksonUtil;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/**
 * 加密的响应体
 */
@Setter
@Getter
public class EncryptedResponse {

    @JsonProperty("data")
    private String data;

    public EncryptedResponse() {
    }

    public EncryptedResponse(String data) {
        this.data = data;
    }


    /**
     * 按加密响应协议保留空字段。
     *
     * @return 加密响应的 JSON 文本
     */
    @Override
    public String toString() {
        return JacksonUtil.toJsonContainNull(this);
    }
}
