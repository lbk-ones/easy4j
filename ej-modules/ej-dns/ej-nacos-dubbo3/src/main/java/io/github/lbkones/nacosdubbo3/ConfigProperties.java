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
package io.github.lbkones.nacosdubbo3;


import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ConfigProperties
 *
 * @author bokun.li
 * @date 2025-05
 */
@Data
@ConfigurationProperties(prefix = "config")
public class ConfigProperties {


    private String configFile;
    private String appConfigFile;
    private String group;
    private String namespace;

    private String url;

}
