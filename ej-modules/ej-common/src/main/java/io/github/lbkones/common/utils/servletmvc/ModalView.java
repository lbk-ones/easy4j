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
package io.github.lbkones.common.utils.servletmvc;
import io.github.lbkones.pure.io.MimeType;
import io.github.lbkones.pure.bean.BeanUtil;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

@Data
@Accessors(chain = true)
public class ModalView implements Serializable {

    private String view;

    private Map<String, Object> modal = new HashMap<>();

    /**
     * 默认使用 THYMELEAF
     */
    private ViewEngine viewEngine;

    private MimeType mimeType = MimeType.TEXT_HTML;

    public static ModalView of(String viewPath) {
        return new ModalView().setView(viewPath);
    }

    public static ModalView of(String viewPath, String key, Object value) {
        return new ModalView().setView(viewPath).put(key, value);
    }

    public static ModalView of(String viewPath, Object object) {
        return new ModalView().setView(viewPath).fromObj(object);
    }

    public static ModalView of(String viewPath, Map<String, Object> object) {
        return new ModalView().setView(viewPath).setModal(object);
    }

    public ModalView put(String name, Object obj) {
        modal.put(name, obj);
        return this;
    }

    public ModalView fromObj(Object object) {
        Map<String, Object> parseMap = BeanUtil.beanToMap(object);
        if (parseMap != null && !parseMap.isEmpty()) modal.putAll(parseMap);
        return this;
    }
}
