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
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

@EqualsAndHashCode(callSuper = true)
@Data
@Accessors(chain = true)
public class GenDto extends GlobalGenConfig {

    // 实体名称 驼峰 帕斯卡命名发 必须是大写
    String domainName;

    // 中文描述
    String cnDesc;

    // 返回的dto名称
    String returnDtoName;


    // 数据库实体类名称
    String entityName;


    public GenDto setAuthor(String author) {
        if (author != null) {
            this.author = author;
        }
        return this;
    }

    public GenDto setUrlPrefix(String urlPrefix) {
        if (StrUtil.endWith(urlPrefix, SP.SLASH)) {
            urlPrefix = StrUtil.replaceLast(urlPrefix, SP.SLASH, "");
        }
        this.urlPrefix = urlPrefix;
        return this;
    }

    public GenDto setDomainName(String domainName) {
        this.domainName = StrUtil.upperFirst(domainName);
        return this;
    }

    @Override
    public GenDto setParentPackageName(String parentPackageName) {
        super.setParentPackageName(parentPackageName);
        return this;
    }

    @Override
    public GenDto setDeleteIfExists(boolean deleteIfExists) {
        super.setDeleteIfExists(deleteIfExists);
        return this;
    }

    @Override
    public GenDto setHeaderDesc(String headerDesc) {
        super.setHeaderDesc(headerDesc);
        return this;
    }

    @Override
    public GenDto setForceDelete(boolean forceDelete) {
        super.setForceDelete(forceDelete);
        return this;
    }

    @Override
    public GenDto setProjectAbsolutePath(String projectAbsolutePath) {
        super.setProjectAbsolutePath(projectAbsolutePath);
        return this;
    }

    @Override
    public GenDto setEntityPackageName(String entityPackageName) {
        super.setEntityPackageName(entityPackageName);
        return this;
    }

    @Override
    public GenDto setControllerPackageName(String controllerPackageName) {
        super.setControllerPackageName(controllerPackageName);
        return this;
    }

    @Override
    public GenDto setControllerReqPackageName(String controllerReqPackageName) {
        super.setControllerReqPackageName(controllerReqPackageName);
        return this;
    }

    @Override
    public GenDto setDtoPackageName(String dtoPackageName) {
        super.setDtoPackageName(dtoPackageName);
        return this;
    }

    @Override
    public GenDto setMapperPackageName(String mapperPackageName) {
        super.setMapperPackageName(mapperPackageName);
        return this;
    }

    @Override
    public GenDto setServiceInterfacePackageName(String serviceInterfacePackageName) {
        super.setServiceInterfacePackageName(serviceInterfacePackageName);
        return this;
    }

    @Override
    public GenDto setServiceImplPackageName(String serviceImplPackageName) {
        super.setServiceImplPackageName(serviceImplPackageName);
        return this;
    }

    @Override
    public GenDto setMapperXmlPackageName(String mapperXmlPackageName) {
        super.setMapperXmlPackageName(mapperXmlPackageName);
        return this;
    }

    @Override
    public GenDto setMapperStructPackageName(String mapperStructPackageName) {
        super.setMapperStructPackageName(mapperStructPackageName);
        return this;
    }

    @Override
    public GenDto setMapperStructClassSimpleName(String mapperStructClassSimpleName) {
        super.setMapperStructClassSimpleName(mapperStructClassSimpleName);
        return this;
    }

    @Override
    public GenDto setCreateTimeName(String createTimeName) {
        super.setCreateTimeName(createTimeName);
        return this;
    }

    @Override
    public GenDto setIsEnabledName(String isEnabledName) {
        super.setIsEnabledName(isEnabledName);
        return this;
    }

    @Override
    public GenDto setIsDeletedName(String isDeletedName) {
        super.setIsDeletedName(isDeletedName);
        return this;
    }


    @Override
    public GenDto setIsDeletedValid(String isDeletedValid) {
        super.setIsDeletedValid(isDeletedValid);
        return this;
    }

    @Override
    public GenDto setIsDeletedNotValid(String isDeletedNotValid) {
        super.setIsDeletedNotValid(isDeletedNotValid);
        return this;
    }

    @Override
    public GenDto setIsEnabledValid(String isEnabledValid) {
        super.setIsEnabledValid(isEnabledValid);
        return this;
    }

    @Override
    public GenDto setIsEnabledNotValid(String isEnabledNotValid) {
        super.setIsEnabledNotValid(isEnabledNotValid);
        return this;
    }
}
