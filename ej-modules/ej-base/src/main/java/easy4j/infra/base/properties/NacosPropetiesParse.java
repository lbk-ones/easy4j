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

import io.github.lbkones.pure.net.ConnectionString;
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

    /**
     * 从本次启动的环境读取 Nacos 连接和配置清单。配置中心与注册中心分别合并，
     * 各自的简写优先于同级分项，最后再继承公共配置。
     *
     * @param env 当前应用环境
     * @param checkConfigUrl 加载远端配置时为 true，仅注册服务时为 false
     * @return 分别供 Nacos 客户端使用的地址、认证信息及数据标识
     * @throws RuntimeException 需要加载配置但缺少配置中心地址或数据标识
     */
    public static NacosPropetiesParse build(Environment env, boolean checkConfigUrl) {
        EjSysProperties ejSysProperties = Easy4j.getEjSysPropertiesFromEnv(env);
        ConnectionString common = ConnectionString.parse(ejSysProperties.getNacosUrl())
                .withDefaults(ejSysProperties.getNacosUsername(), ejSysProperties.getNacosPassword());
        ConnectionString config = ConnectionString.parse(ejSysProperties.getNacosConfigUrl())
                .withDefaults(
                        StrUtil.blankToDefault(ejSysProperties.getNacosConfigUsername(), common.username()),
                        StrUtil.blankToDefault(ejSysProperties.getNacosConfigPassword(), common.password()));
        ConnectionString discovery = ConnectionString.parse(ejSysProperties.getNacosDiscoveryUrl())
                .withDefaults(
                        StrUtil.blankToDefault(ejSysProperties.getNacosDiscoveryUsername(), common.username()),
                        StrUtil.blankToDefault(ejSysProperties.getNacosDiscoveryPassword(), common.password()));

        String commonGroup = ejSysProperties.getNacosGroup();
        String nacosNameSpace = ejSysProperties.getNacosNameSpace();
        String configGroup = ejSysProperties.getNacosConfigGroup();
        String discoveryGroup = ejSysProperties.getNacosDiscoveryGroup();
        NacosPropetiesParse result = new NacosPropetiesParse();
        result.setNacosUrl(common.url());
        result.setNacosUsername(common.username());
        result.setNacosPassword(common.password());
        result.setNacosNamespace(nacosNameSpace);
        result.setNacosGroup(commonGroup);

        result.setNacosConfigUsername(config.username());
        result.setNacosConfigPassword(config.password());
        result.setNacosConfigUrl(StrUtil.blankToDefault(config.url(), common.url()));
        result.setNacosConfigNameSpace(
                StrUtil.blankToDefault(ejSysProperties.getNacosConfigNamespace(), nacosNameSpace));
        result.setNacosConfigGroup(StrUtil.blankToDefault(configGroup, commonGroup));

        result.setNacosDiscoveryUsername(discovery.username());
        result.setNacosDiscoveryPassword(discovery.password());
        result.setNacosDiscoveryUrl(StrUtil.blankToDefault(discovery.url(), common.url()));
        result.setNacosDiscoveryNameSpace(
                StrUtil.blankToDefault(ejSysProperties.getNacosDiscoveryNamespace(), nacosNameSpace));
        result.setNacosDiscoveryGroup(StrUtil.blankToDefault(discoveryGroup, commonGroup));
        result.setNacosConfigFileExtension(ejSysProperties.getNacosConfigFileExtension());
        List<String> dataIds = ListTs.splitToList(ejSysProperties.getDataIds(), SP.COMMA);
        List<NacosDataId> dataIdsList = ListTs.mutableListOf();
        String defaultGroup = StrUtil.firstNonBlank(commonGroup, configGroup, discoveryGroup);
        for (String entry : dataIds) {
            String dataId = result.getDataId(entry);
            String group = result.getGroup(entry, defaultGroup);
            NacosDataId nacosDataId = new NacosDataId();
            nacosDataId.setDataId(dataId);
            nacosDataId.setGroup(group);
            dataIdsList.add(nacosDataId);
        }
        result.setDataIds(dataIdsList);
        if (checkConfigUrl) {
            String configUrl = result.getNacosConfigUrl();
            if (StrUtil.isBlank(configUrl) || dataIdsList.isEmpty()) {
                throw new RuntimeException("please check nacos config!");
            }
        }
        return result;
    }

}
