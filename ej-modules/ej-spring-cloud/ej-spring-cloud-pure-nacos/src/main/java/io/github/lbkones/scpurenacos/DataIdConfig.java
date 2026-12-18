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

import lombok.Getter;

import java.util.Objects;

/**
 * 这个配置类是从nacos搬运过来的
 * @since 2.1.6
 */
@Getter
public class DataIdConfig {

    /**
     * the data id of extended configuration.
     */
    private String dataId;

    /**
     * the group of extended configuration, the default value is DEFAULT_GROUP.
     */
    private String group = "DEFAULT_GROUP";

    /**
     * whether to support dynamic refresh, the default does not support .
     */
    private boolean refresh = false;

    public DataIdConfig() {
    }

    public DataIdConfig(String dataId) {
        this.dataId = dataId;
    }

    public DataIdConfig(String dataId, String group) {
        this(dataId);
        this.group = group;
    }

    public DataIdConfig(String dataId, boolean refresh) {
        this(dataId);
        this.refresh = refresh;
    }

    public DataIdConfig(String dataId, String group, boolean refresh) {
        this(dataId, group);
        this.refresh = refresh;
    }

    public DataIdConfig setDataId(String dataId) {
        this.dataId = dataId;
        return this;
    }

    public DataIdConfig setGroup(String group) {
        this.group = group;
        return this;
    }

    public DataIdConfig setRefresh(boolean refresh) {
        this.refresh = refresh;
        return this;
    }

    @Override
    public String toString() {
        return "Config{" + "dataId='" + dataId + '\'' + ", group='" + group + '\''
                + ", refresh=" + refresh + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        DataIdConfig config = (DataIdConfig) o;
        return refresh == config.refresh && Objects.equals(dataId, config.dataId)
                && Objects.equals(group, config.group);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dataId, group, refresh);
    }

}