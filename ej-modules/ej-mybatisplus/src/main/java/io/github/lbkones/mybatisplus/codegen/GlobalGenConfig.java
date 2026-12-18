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
package io.github.lbkones.mybatisplus.codegen;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.text.SP;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class GlobalGenConfig {
    // 父包名称
    String parentPackageName;

    // 项目所在绝对路径
    String projectAbsolutePath;

    // 生成controller中的url前缀 格式为  xxx/xxx  后面的地址根据domainName转小写自动生成
    String urlPrefix;

    // 存在则删除
    boolean deleteIfExists;

    // 类文件头注释
    String headerDesc = "no desc";

    // 作者
    String author = "bokun.li";

    // 只删除
    boolean forceDelete = false;

    // domains 路径
    private String entityPackageName = "domains";

    // controller 路径
    private String controllerPackageName = "controller";

    // controller.req 路径
    private String controllerReqPackageName = "controller.req";

    // dto 路径
    private String dtoPackageName = "dto";

    // mapper 路径
    private String mapperPackageName = "mapper";

    // xml路径
    private String mapperXmlPackageName = "mappers";

    // service 路径
    private String serviceInterfacePackageName = "service";

    // service 路径
    private String serviceImplPackageName = "service.impl";

    // mapstruct 路径
    private String mapperStructPackageName = "mapstruct";

    // mapstruct 类的名称
    private String mapperStructClassSimpleName = "MapperStruct";

    // 创建时间字段名称
    private String createTimeName = "createTime";

    // 是否启用字段名称
    private String isEnabledName = "isEnabled";

    // 是否删除字段名称
    private String isDeletedName = "isDeleted";

    // 已删除对应的值
    private String isDeletedValid = "0";

    // 未删除对应的值
    private String isDeletedNotValid = "1";

    // 已启用对应的值
    private String isEnabledValid = "1";

    // 未启用对应的值
    private String isEnabledNotValid = "0";


    public GlobalGenConfig setUrlPrefix(String urlPrefix) {
        if (StrUtil.endWith(urlPrefix, SP.SLASH)) {
            urlPrefix = StrUtil.replaceLast(urlPrefix, SP.SLASH, "");
        }
        this.urlPrefix = urlPrefix;
        return this;
    }
}
