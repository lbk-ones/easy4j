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
package io.github.lbkones.configapi;

import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;

import java.util.Map;

public abstract class AbstractCcSpi extends StandAbstractEasy4jResolve implements CcSpi {
    public Map<String, String> bootParameters;

    public ConfigChange configChange;

    @Override
    public void setBootParameters(Map<String, String> bootParameters) {
        this.bootParameters = bootParameters;
    }

    @Override
    public void subscribe(ConfigChange configChange) {
        if(this.configChange==null) this.configChange = configChange;
    }

}
