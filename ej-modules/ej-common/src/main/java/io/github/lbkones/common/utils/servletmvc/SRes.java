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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.common.utils.json.JacksonUtil;
import lombok.Data;

import java.io.Serializable;

@Data
public class SRes implements Serializable {

    int status;

    Object data;

    String message;

    public static SRes success(Object data){
        SRes sRes = new SRes();
        sRes.setData(data);
        sRes.setStatus(1);
        return sRes;
    }

    public static SRes error(Object data){
        SRes sRes = new SRes();
        sRes.setData(data);
        sRes.setStatus(0);
        return sRes;
    }
    public static SRes error(String data){
        SRes sRes = new SRes();
        sRes.setData(null);
        sRes.setMessage(StrUtil.blankToDefault(data,"系统错误"));
        sRes.setStatus(0);
        return sRes;
    }

    @Override
    public String toString() {
        return JacksonUtil.toJsonContainNull(this);
    }
}
