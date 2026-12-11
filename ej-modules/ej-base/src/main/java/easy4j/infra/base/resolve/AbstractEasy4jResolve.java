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
package easy4j.infra.base.resolve;

import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.exception.EasyException;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.context.properties.bind.Binder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.ServerSocket;
import java.util.*;
import java.util.stream.Collectors;

/**
 * AbstractEasy4jResolve
 *
 * @author bokun.li
 * @date 2025-05
 */
public abstract class AbstractEasy4jResolve<T, R> implements Easy4jResolve<T, R> {

    public static List<String> splitUrl(String p) {
        if(StrUtil.isBlank(p)) return ListTs.newArrayList();
        String[] split = p.split(SP.AT);

        String url = null;
        String userName = null;
        String password = null;
        try {
            url = split[0];
            String s = String.join(SP.AT, Arrays.copyOfRange(split, 1, split.length));
            String[] split1 = s.split(SP.COLON);
            userName = split1[0];
            password = String.join(SP.COLON, Arrays.copyOfRange(split1, 1, split1.length));
        } catch (Exception e) {

        }
        return ListTs.asList(url, userName, password)
                .stream()
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toList());

    }

    public static String getUrl(String p) {
        List<String> strings = splitUrl(p);
        return ListTs.get(strings, 0);
    }

    public String getHost(String p) {
        return Optional.ofNullable(p).map(e ->
                getUrl(p)
        ).map(e -> {
            String[] split = e.split("//");
            return ListTs.get(ListTs.asList(split), split.length - 1);
        }).map(e -> {
            String[] split = e.split(":");
            return ListTs.get(ListTs.asList(split), 0);
        }).orElse(null);
    }

    public String getPort(String p) {
        return Optional.ofNullable(p).map(e ->
                getUrl(p)
        ).map(e -> {
            String[] split = e.split("//");
            return ListTs.get(ListTs.asList(split), split.length - 1);
        }).map(e -> {
            String[] split = e.split(":");
            return ListTs.get(ListTs.asList(split), split.length - 1);
        }).map(e -> {
            try {
                int i = Integer.parseInt(e);
                return String.valueOf(i);
            } catch (Exception e2) {
                return "80";
            }
        }).orElse(null);
    }

    public static String getUsername(String p) {
        List<String> strings = splitUrl(p);
        return ListTs.get(strings, 1);
    }

    public static String getPassword(String p) {
        List<String> strings = splitUrl(p);
        return StrUtil.blankToDefault(ListTs.get(strings, 2), ListTs.get(strings, 1));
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
     * 设置Spring环境值
     *
     * @author bokun.li
     * @date 2025-06-05 21:38:46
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
                if (ObjectUtil.isNotEmpty(value)) {
                    Map properties2 = (Map) properties;
                    properties2.put(staticV, value);
                }
            }
        }


    }

    /**
     * 兼容获取数据库地址 以 url+@+username+:+password 方式拼接
     *
     * @author bokun.li
     * @date 2025/6/10
     */
    public static String getNormalDbUrl() {
        String url1 = Easy4j.getProperty(SysConstant.DB_URL_STR);
        String username = Easy4j.getProperty(SysConstant.DB_USER_NAME);
        String password = Easy4j.getProperty(SysConstant.DB_USER_PASSWORD);
        if (StrUtil.isNotBlank(url1)) {
            if (StrUtil.isNotBlank(username) && StrUtil.isNotBlank(password)) {
                url1 += SP.AT + username + SP.COLON + password;
            }
        } else {
            url1 = Easy4j.getProperty(SysConstant.DB_URL_STR_NEW);
            String username1 = StrUtil.blankToDefault(getUsername(url1), username);
            String password1 = StrUtil.blankToDefault(getPassword(url1), password);
            url1 = getUrl(url1) + SP.AT + username1 + SP.COLON + password1;
        }
        return url1;

    }

    // 兼容获取dataIds 如果没有后缀加上后缀
    public String getNormalDataIds(EjSysProperties ejSysProperties) {
        String dataIds = ejSysProperties.getDataIds();
        if (StrUtil.isBlank(dataIds)) {
            throw new EasyException("not get data-ids from env!");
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
