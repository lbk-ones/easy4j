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
package easy4j.sca.test.scaacount.controller;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.utils.json.JacksonUtil;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * 演示配置查询和页面跳转，只有查询接口需要读取完整的当前配置。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Controller
public class Test {


    @PostMapping("httpGet")
    @ResponseBody
    public EasyResult<String> httpGet() {
        EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
        return EasyResult.ok(JacksonUtil.toJson(ejSysProperties));
    }

    /**
     * 直接进入示例页面，不依赖应用的配置项。
     *
     * @return 首页视图名
     */
    @GetMapping("index2")
    String httpGet2() {
        return "index";
    }
}
