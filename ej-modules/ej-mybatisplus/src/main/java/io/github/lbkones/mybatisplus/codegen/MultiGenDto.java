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

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.collection.ListTs;
import lombok.Data;
@Data
public class MultiGenDto {

    GlobalGenConfig globalGenConfig;

    public MultiGenDto(GlobalGenConfig globalGenConfig) {
        this.globalGenConfig = globalGenConfig;
    }

    public static MultiGenDto build(GlobalGenConfig globalGenConfig_){
        return new MultiGenDto(globalGenConfig_);
    }

    /**
     * domainName-returnDtoName-cnDesc-entityName
     *
     * domainName 可以随意命名
     * returnDtoName 这个dto的名称必须存在
     * cnDesc 简短描述这个是啥
     * entityName 数据库实体类的名称 这个必须存在
     *
     * @param patterns 固定格式字符串
     * @return GenDto[]
     */
    public GenDto[] multiGen(String... patterns) {
        GenDto[] genDtos = new GenDto[patterns.length];
        int i = 0;
        for (String pattern : patterns) {
            String[] split = pattern.split("-");
            String domainName = ListTs.get(split, 0);
            String returnDtoName = ListTs.get(split, 1);
            String cnDesc = ListTs.get(split, 2);
            String entityName = ListTs.get(split, 3);
            GenDto genDto = new GenDto();
            BeanUtil.copyProperties(globalGenConfig,genDto);
            genDto.setDomainName(domainName)
                    .setReturnDtoName(returnDtoName)
                    .setCnDesc(cnDesc)
                    .setHeaderDesc(cnDesc)
                    .setEntityName(entityName);
            genDtos[i] = genDto;
            i++;
        }
        return genDtos;
    }
}
