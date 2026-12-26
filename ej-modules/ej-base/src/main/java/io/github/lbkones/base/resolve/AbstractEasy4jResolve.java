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
package io.github.lbkones.base.resolve;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.context.properties.bind.Binder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.ServerSocket;
import java.util.*;

/**
 * 提供启动期属性映射和旧版连接解析入口，连接语法统一交给 ej-pure。
 * 子类负责中间件特有的默认值及目标属性选择。
 *
 * @param <T> 传入解析器的配置载体
 * @param <R> 解析所需的附加参数
 */
public abstract class AbstractEasy4jResolve<T, R> implements Easy4jResolve<T, R> {

    /**
     * 按现有语法解析启动配置中的连接简写。失败时只公开属性键，避免回显内联凭据。
     *
     * @param key 简写对应的固定配置键
     * @param value 可为空的原始配置值
     * @return 解析结果，空配置保留原有的回退语义
     * @throws IllegalArgumentException 连接简写只有认证信息而缺少地址
     */
    protected static ConnectionString parseConnection(String key, String value) {
        try {
            return ConnectionString.parse(value);
        } catch (IllegalArgumentException failure) {
            throw new StartupFailure.InvalidArgument(key + " 的连接简写缺少地址。",
                    "请在 " + key + " 的 @ 前填写连接地址，并检查地址占位符是否为空。", failure);
        }
    }

    /**
     * 按历史顺序提供可修改的非空字段列表，单段密码仍放在第二项。
     * 新代码直接使用 {@link ConnectionString#parse} 区分空密码和缺省值。
     *
     * @param p 可为空的连接简写
     * @return 地址、用户名和密码中非空白的字段，未配置时为空列表
     */
    public static List<String> splitUrl(String p) {
        ConnectionString connection = ConnectionString.parse(p);
        List<String> parts = ListTs.newArrayList();
        if (connection.url() != null) {
            parts.add(connection.url());
        }
        if (StrUtil.isNotBlank(connection.username())) {
            parts.add(connection.username());
        }
        if (StrUtil.isNotBlank(connection.password())) {
            parts.add(connection.password());
        }
        return parts;
    }

    /**
     * 提取去掉凭据的原始地址。
     *
     * @param p 可为空的连接简写
     * @return 地址，未配置时为 null
     */
    public static String getUrl(String p) {
        return ConnectionString.parse(p).url();
    }

    /**
     * 获取服务地址中首个节点的主机名。
     *
     * @param p 可为空的连接简写
     * @return 主机名或 IP，未配置时为 null
     */
    public String getHost(String p) {
        return ConnectionString.parse(p).host();
    }

    /**
     * 兼容旧版未指定端口时使用 80 的行为。
     *
     * @param p 可为空的连接简写
     * @return 首个节点的端口字符串，未配置地址时为 null
     */
    public String getPort(String p) {
        ConnectionString connection = ConnectionString.parse(p);
        return connection.url() == null ? null : String.valueOf(connection.port(80));
    }

    /**
     * 保留旧接口取第二段的约定，单段密码也会作为第二段返回。
     *
     * @param p 可为空的连接简写
     * @return 第二段内容，未配置时为 null
     */
    public static String getUsername(String p) {
        return ListTs.get(splitUrl(p), 1);
    }

    /**
     * 读取简写中的密码，兼容仅提供密码的写法。
     *
     * @param p 可为空的连接简写
     * @return 原始密码，显式空密码返回空串，缺省返回 null
     */
    public static String getPassword(String p) {
        return ConnectionString.parse(p).password();
    }

    public String getDbType() {
        return Easy4j.getDbType();
    }

    public String getDbUrl() {
        return Easy4j.getDbUrl();
    }

    public String getProperty(String name) {
        return Easy4j.getProperty(name);
    }


    public void setProperties(Properties properties, String proName, String value) {
        if (StrUtil.isNotBlank(value) && StrUtil.isNotBlank(proName)) {
            properties.setProperty(proName, value);
        }
    }

    public void setPropertiesArr(Properties properties, String[] proName, String value) {
        if (StrUtil.isNotBlank(value) && proName != null) {
            for (String s : proName) {
                properties.setProperty(s, value);
            }
        }
    }


    public static String getEjSysPropertyName(Field field) {
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers) || Modifier.isTransient(modifiers)) {
            return null;
        }
        String name = field.getName();
        String underlineCase = StrUtil.toUnderlineCase(name);
        String lowerCase = underlineCase.toLowerCase();
        String s = lowerCase.replaceAll(SP.UNDERSCORE, SP.DASH);
        return SysConstant.PARAM_PREFIX + SP.DOT + s;
    }


    /**
     * 绑定当前 Easy4j 环境中声明的 Spring Config Data 导入项。
     *
     * @return 配置导入项列表
     */
    public static List<String> getConfigImports() {

        return Binder.get(Easy4j.currentEnvironment())
                .bind(SysConstant.SPRING_CONFIG_IMPORT, String[].class)
                .map(ListTs::asList)
                .orElse(ListTs.newArrayList());
    }

    public List<String> splitDataId(String dataId) {
        List<String> list = ListTs.newArrayList();
        if (dataId.contains("?")) {
            String[] split = dataId.split("\\?group=");
            list = ListTs.asList(split);
        } else {
            list.add(dataId);
        }
        return list;
    }

    public String getDataId(String dataId) {
        List<String> strings = splitDataId(dataId);
        return ListTs.get(strings, 0);
    }

    public String getGroup(String dataId, String group) {
        List<String> strings = splitDataId(dataId);
        return StrUtil.blankToDefault(ListTs.get(strings, 1), group);
    }


    /**
     * 将有效配置写入目标 Spring 键或其别名。Properties 使用字符串值，
     * 引导 Map 保留原类型，显式空的数据库密码也需要覆盖早期默认值。
     *
     * @param properties 目标 Properties 或可写 Map，为空时跳过
     * @param name 属性名称，空白时跳过
     * @param value 待写入的属性值，为 null 时保留原值
     */
    public void setSpringProperty(Object properties, String name, Object value) {
        if (null == properties || StrUtil.isBlank(name)) {
            return;
        }
        String[] staticVs = EjSysProperties.getStaticVs(name);

        if (null == staticVs || staticVs.length == 0 || Arrays.stream(staticVs).noneMatch(StrUtil::isNotBlank)) {
            staticVs = new String[]{name};
        }

        for (String staticV : staticVs) {
            if (Properties.class.getName().equals(properties.getClass().getName())) {
                Properties properties1 = (Properties) properties;
                if (Objects.nonNull(value)) {
                    properties1.setProperty(staticV, Convert.toStr(value));
                }
            } else if (properties instanceof Map) {
                boolean emptyPassword = SysConstant.DB_USER_PASSWORD.equals(name) && SP.EMPTY.equals(value);
                if (ObjectUtil.isNotEmpty(value) || emptyPassword) {
                    Map properties2 = (Map) properties;
                    properties2.put(staticV, value);
                }
            }
        }


    }

    /**
     * 读取当前应用主数据源的有效连接参数。优先使用已展开的 Spring 配置，
     * 引导阶段尚未生成 Spring 地址时，从 Easy4j 简写解析并补齐缺失的凭据。
     *
     * @return 主库连接参数，未配置的字段为 null
     */
    public static ConnectionString getDbConnection() {
        String url = Easy4j.getProperty(SysConstant.DB_URL_STR);
        String username = Easy4j.getProperty(SysConstant.DB_USER_NAME);
        String password = Easy4j.getProperty(SysConstant.DB_USER_PASSWORD);
        if (StrUtil.isNotBlank(url)) {
            return new ConnectionString(url, username, password);
        }
        return ConnectionString.parse(Easy4j.getProperty(SysConstant.DB_URL_STR_NEW))
                .withDefaults(username, password);
    }

    /**
     * 为仍使用字符串的调用方组装主库简写。未提供密码时只返回地址，
     * 避免将缺失的凭据拼接成字面量 null。返回值可能包含密码，不可写入日志。
     *
     * @return 主库地址及可用凭据，未配置地址时为 null
     */
    public static String getNormalDbUrl() {
        ConnectionString connection = getDbConnection();
        if (connection.url() == null || connection.password() == null) {
            return connection.url();
        }
        return connection.url() + SP.AT + StrUtil.blankToDefault(connection.username(), SP.EMPTY)
                + SP.COLON + connection.password();
    }

    /**
     * 补齐旧版 Nacos 文档清单的默认后缀，保留每个文档单独指定的分组。
     *
     * @param ejSysProperties 当前应用配置
     * @return 逗号分隔的文档清单
     * @throws StartupFailure.InvalidProperty 缺少必需的文档清单
     */
    public String getNormalDataIds(EjSysProperties ejSysProperties) {
        String dataIds = ejSysProperties.getDataIds();
        if (StrUtil.isBlank(dataIds)) {
            throw new StartupFailure.InvalidProperty("Nacos 未指定要读取的配置文档。",
                    "请设置 " + SysConstant.EASY4J_NACOS_DATA_IDS + "，多个 Data ID 用逗号分隔。");
        }
        String nacosConfigFileExtension = ejSysProperties.getNacosConfigFileExtension();
        List<String> objects = ListTs.newArrayList();
        for (String normalDataId : ListTs.asList(dataIds.split(SP.COMMA))) {
            String dataId = getDataId(normalDataId);
            String group = getGroup(normalDataId, null);
            String _nacosConfigFileExtension = StrUtil.blankToDefault(StrUtil.subSuf(dataId, dataId.lastIndexOf(SP.DOT) + 1), nacosConfigFileExtension);
            if (!dataId.endsWith(SP.DOT + _nacosConfigFileExtension)) {
                String dataIds2 = dataId + SP.DOT + _nacosConfigFileExtension;
                if (StrUtil.isNotBlank(group)) {
                    dataIds2 += "?group=" + group;
                }
                objects.add(dataIds2);
            } else {
                if (StrUtil.isNotBlank(group)) {
                    dataId += "?group=" + group;
                }
                objects.add(dataId);
            }
        }

        return String.join(SP.COMMA, objects);
    }


    /**
     * 获取日志地址
     *
     * @author bokun.li
     * @date 2025/7/1
     */
    public String getLogPath() {
        String path = "";
        if (SystemUtil.getOsInfo().isWindows()) {
            path = "logs";
        } else {
            path = Easy4j.getProperty(SysConstant.EASY4J_LOG_PATH,"logs");
            //path = "/app/logs";
        }
        return path;
    }


    /**
     * 寻找合适的端口
     *
     * @author bokun.li
     * @date 2025/7/7
     */
    public static int findAvailablePort(int defaultPort) {
        int portTmp = defaultPort;
        while (portTmp < 65535) {
            if (isPortUsed(portTmp)) {
                return portTmp;
            } else {
                portTmp++;
            }
        }
        portTmp = defaultPort--;
        while (portTmp > 0) {
            if (isPortUsed(portTmp)) {
                return portTmp;
            } else {
                portTmp--;
            }
        }
        throw new RuntimeException("no available port.");
    }

    public static boolean isPortUsed(int port) {
        boolean used = false;
        try (ServerSocket serverSocket = new ServerSocket(port)) {
        } catch (IOException e) {
            System.out.println(LogUtil.compact("the, port[" + port + "] is in use."));
            used = true;
        }
        return !used;
    }

}
