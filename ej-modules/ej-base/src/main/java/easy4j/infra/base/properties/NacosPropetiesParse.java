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
package easy4j.infra.base.properties;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.resolve.StandAbstractEasy4jResolve;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * 兼容解析nacos的配置参数
 *
 * @author bokun.li
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NacosPropetiesParse extends StandAbstractEasy4jResolve {

    private String nacosUrl;
    private String nacosUsername;
    private String nacosPassword;
    private String nacosNamespace;
    private String nacosGroup;

    private String nacosConfigUsername;
    private String nacosConfigPassword;
    private String nacosConfigUrl;
    private String nacosConfigNameSpace;
    private String nacosConfigFileExtension;
    private String nacosConfigGroup;

    private String nacosDiscoveryUsername;
    private String nacosDiscoveryPassword;
    private String nacosDiscoveryUrl;
    private String nacosDiscoveryNameSpace;
    private String nacosDiscoveryGroup;

    private List<NacosDataId> dataIds;


    @Data
    public static class NacosDataId {
        private String dataId;
        private String group;
    }

    public static NacosPropetiesParse build(Environment env, boolean checkConfigUrl) {
        EjSysProperties ejSysProperties = Easy4j.getEjSysPropertiesFromEnv(env);
        String nacosUrl1 = getUrl(ejSysProperties.getNacosUrl());
        String nacosUsername1 = StrUtil.blankToDefault(getUsername(ejSysProperties.getNacosUrl()), ejSysProperties.getNacosUsername());
        String nacosPassword1 = StrUtil.blankToDefault(getPassword(ejSysProperties.getNacosUrl()), ejSysProperties.getNacosPassword());
        String nacosGroup1 = ejSysProperties.getNacosGroup();
        String nacosNameSpace = ejSysProperties.getNacosNameSpace();
        String nacosConfigUrl1 = getUrl(ejSysProperties.getNacosConfigUrl());
        String nacosConfigNamespace = ejSysProperties.getNacosConfigNamespace();
        String nacosConfigUsername1 = StrUtil.blankToDefault(getUsername(ejSysProperties.getNacosConfigUrl()), ejSysProperties.getNacosConfigUsername());
        String nacosConfigPassword1 = StrUtil.blankToDefault(getPassword(ejSysProperties.getNacosConfigUrl()), ejSysProperties.getNacosConfigPassword());
        ;
        String nacosConfigGroup1 = ejSysProperties.getNacosConfigGroup();
        String nacosDiscoveryUrl = getUrl(ejSysProperties.getNacosDiscoveryUrl());
        String nacosDiscoveryUsername1 = StrUtil.blankToDefault(getUsername(ejSysProperties.getNacosDiscoveryUrl()), ejSysProperties.getNacosDiscoveryUsername());
        ;
        String nacosDiscoveryPassword1 = StrUtil.blankToDefault(getPassword(ejSysProperties.getNacosDiscoveryUrl()), ejSysProperties.getNacosDiscoveryPassword());
        String nacosDiscoveryNamespace = ejSysProperties.getNacosDiscoveryNamespace();
        String nacosDiscoveryGroup1 = ejSysProperties.getNacosDiscoveryGroup();


        NacosPropetiesParse nacosPropetiesParse = new NacosPropetiesParse();
        nacosPropetiesParse.setNacosUrl(nacosUrl1);
        nacosPropetiesParse.setNacosUsername(nacosUsername1);
        nacosPropetiesParse.setNacosPassword(nacosPassword1);
        nacosPropetiesParse.setNacosNamespace(nacosNameSpace);
        nacosPropetiesParse.setNacosGroup(nacosGroup1);
        nacosPropetiesParse.setNacosConfigUsername(StrUtil.blankToDefault(nacosConfigUsername1, nacosUsername1));
        nacosPropetiesParse.setNacosConfigPassword(StrUtil.blankToDefault(nacosConfigPassword1, nacosPassword1));
        nacosPropetiesParse.setNacosConfigUrl(StrUtil.blankToDefault(nacosConfigUrl1, nacosUrl1));
        nacosPropetiesParse.setNacosConfigNameSpace(StrUtil.blankToDefault(nacosConfigNamespace, nacosNameSpace));
        nacosPropetiesParse.setNacosConfigGroup(StrUtil.blankToDefault(nacosConfigGroup1, nacosGroup1));
        nacosPropetiesParse.setNacosDiscoveryUsername(StrUtil.blankToDefault(nacosDiscoveryUsername1, nacosUsername1));
        nacosPropetiesParse.setNacosDiscoveryPassword(StrUtil.blankToDefault(nacosDiscoveryPassword1, nacosPassword1));
        nacosPropetiesParse.setNacosDiscoveryUrl(StrUtil.blankToDefault(nacosDiscoveryUrl, nacosUrl1));
        nacosPropetiesParse.setNacosDiscoveryNameSpace(StrUtil.blankToDefault(nacosDiscoveryNamespace, nacosNameSpace));
        nacosPropetiesParse.setNacosDiscoveryGroup(StrUtil.blankToDefault(nacosDiscoveryGroup1, nacosGroup1));
        nacosPropetiesParse.setNacosConfigFileExtension(ejSysProperties.getNacosConfigFileExtension());
        String dataIds1 = ejSysProperties.getDataIds();
        List<String> strings = ListTs.splitToList(dataIds1, SP.COMMA);
        List<NacosDataId> dataIdsList = ListTs.mutableListOf();
        for (String string : strings) {
            String dataId = nacosPropetiesParse.getDataId(string);
            String defaultGroup = StrUtil.firstNonBlank(nacosGroup1, nacosConfigGroup1, nacosDiscoveryGroup1);
            String group = nacosPropetiesParse.getGroup(string, defaultGroup);
            NacosDataId nacosDataId = new NacosDataId();
            nacosDataId.setDataId(dataId);
            nacosDataId.setGroup(group);
            dataIdsList.add(nacosDataId);
        }
        nacosPropetiesParse.setDataIds(dataIdsList);
        if (checkConfigUrl) {
            String nacosConfigUrl2 = nacosPropetiesParse.getNacosConfigUrl();
            if (StrUtil.isBlank(nacosConfigUrl2) || dataIdsList.isEmpty()) {
                throw new RuntimeException("please check nacos config!");
            }
        }
        return nacosPropetiesParse;
    }

}
