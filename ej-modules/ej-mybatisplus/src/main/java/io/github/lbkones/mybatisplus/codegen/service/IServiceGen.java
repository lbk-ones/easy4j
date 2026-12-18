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
package io.github.lbkones.mybatisplus.codegen.service;

import io.github.lbkones.mybatisplus.codegen.AbstractGen;
import io.github.lbkones.mybatisplus.codegen.ObjectValue;
import io.github.lbkones.mybatisplus.codegen.servlet.PreviewRes;
import lombok.Data;
import lombok.EqualsAndHashCode;

@EqualsAndHashCode(callSuper = true)
@Data
public class IServiceGen extends AbstractGen {

    public String getFilePath() {
        String parentPackagePath = parsePackage(this.getParentPackageName());
        return joinPath(this.getProjectAbsolutePath(), SRC_MAIN_JAVA
                , parentPackagePath
                , parsePackage(getServiceInterfacePackageName())
                , "I"+this.getDomainName() + "Service.java");
    }

    public String gen(boolean isPreview, boolean isServer, ObjectValue objectValue) {
        notNull(this.getEntityName(),"entityName");
        notNull(this.getServiceInterfacePackageName(),"serviceInterfacePackageName");
        String filePath = this.getFilePath();
        String res = loadTemplate(filePath, "temp", "IServiceGen.ftl", this, isPreview);
        PreviewRes previewRes = new PreviewRes();
        PreviewRes.PInfo pInfo = new PreviewRes.PInfo("Service");
        String fName = "I"+this.getDomainName() + "Service.java";
        pInfo.add(fName,res);
        previewRes.add(pInfo);
        objectValue.setObject(previewRes);
        return res;
    }


}
