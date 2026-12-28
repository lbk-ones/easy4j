package io.github.lbkones.scpurenacos;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.client.config.filter.impl.ConfigFilterChainManager;
import com.alibaba.nacos.client.config.filter.impl.ConfigResponse;
import com.alibaba.nacos.client.config.impl.ClientWorker;
import com.alibaba.nacos.client.config.impl.ConfigServerListManager;
import com.alibaba.nacos.client.env.NacosClientProperties;
import com.alibaba.nacos.client.utils.ClientBasicParamUtil;
import org.springframework.util.ClassUtils;

import java.util.Collections;
import java.util.Properties;

/**
 * 用 Nacos Client 3.2.2 的配置工作线程访问旧服务端以空租户存储的默认空间。
 * 标准配置服务会把空租户重写为 public，因此将依赖 SDK 实现类的部分隔离在此处。
 * 加载器串行创建、登记监听和关闭本实例，推送线程、鉴权及重连均由 SDK 管理。
 */
final class LegacyDefaultNamespaceClient implements AutoCloseable {

    private static final String EMPTY_TENANT = "";

    private final ConfigFilterChainManager filters;
    private final ConfigServerListManager servers;
    private final ClientWorker worker;

    /**
     * 判断当前 SDK 是否确实将默认空间解析成 public，避免覆盖云环境指定的租户。
     *
     * @param properties 标准客户端使用的连接参数
     * @return 仅在新版 SDK 实际选中 public 时返回 true，旧 SDK 已直接使用空租户
     */
    static boolean usesPublicNamespace(Properties properties) {
        /*
         * 2.x 客户端不存在该解析类。先按名称判断，避免旧版宿主发生类链接错误。
         */
        return ClassUtils.isPresent("com.alibaba.nacos.client.utils.ClientBasicParamUtil",
                LegacyDefaultNamespaceClient.class.getClassLoader())
                && NacosConfigConstants.DEFAULT_NAMESPACE.equals(
                        ClientBasicParamUtil.parseNamespace(NacosClientProperties.PROTOTYPE.derive(properties)));
    }

    /**
     * 从原有连接参数派生独立的客户端配置，只对本实例固定使用空租户。
     *
     * @param properties 含服务地址和凭据的客户端参数，不修改调用方传入的对象
     * @throws NacosException 无法启动服务列表或配置工作线程
     */
    LegacyDefaultNamespaceClient(Properties properties) throws NacosException {
        NacosClientProperties settings = NacosClientProperties.PROTOTYPE.derive(properties);
        settings.setProperty(PropertyKeyConst.NAMESPACE, EMPTY_TENANT);
        filters = new ConfigFilterChainManager(settings.asProperties());
        servers = new ConfigServerListManager(settings);
        try {
            servers.start();
            worker = new ClientWorker(filters, servers, settings);
        } catch (NacosException | RuntimeException ex) {
            closeServersAfterFailure(ex);
            throw ex;
        }
    }

    /**
     * 查询空租户下的配置，补齐过滤器所需的标识后使用 SDK 原有解密和过滤链。
     *
     * @param dataId 配置名称
     * @param group 分组，未指定时使用 SDK 默认分组
     * @param timeoutMs 单次读取超时，单位为毫秒
     * @return 处理后的配置文本，服务端未找到时返回 null
     * @throws NacosException 读取或过滤失败
     */
    String getConfig(String dataId, String group, long timeoutMs) throws NacosException {
        ConfigResponse response = worker.getServerConfig(dataId, group, EMPTY_TENANT, timeoutMs, false);
        if (response.getContent() == null) {
            return null;
        }
        response.setDataId(dataId);
        response.setGroup(group);
        response.setTenant(EMPTY_TENANT);
        filters.doFilter(null, response);
        return response.getContent();
    }

    /**
     * 在本次读取使用的空租户连接上订阅，确保缓存键、推送和重新拉取使用相同租户。
     *
     * @param dataId 已成功加载的配置名称
     * @param group 该配置所属分组
     * @param listener 配置变更回调，随工作线程关闭一并释放
     * @throws NacosException 订阅失败
     */
    void addListener(String dataId, String group, Listener listener) throws NacosException {
        worker.addTenantListeners(dataId, group, Collections.singletonList(listener));
    }

    /**
     * 先停止订阅、登录和重连，再释放服务列表资源。
     *
     * @throws NacosException SDK 关闭失败
     */
    @Override
    public void close() throws NacosException {
        try {
            worker.shutdown();
        } catch (NacosException | RuntimeException ex) {
            closeServersAfterFailure(ex);
            throw ex;
        }
        servers.shutdown();
    }

    /**
     * 工作线程初始化或关闭失败后仍需释放服务列表，保留触发清理的原始异常。
     *
     * @param failure 需要附加清理异常的原始失败
     */
    private void closeServersAfterFailure(Exception failure) {
        try {
            servers.shutdown();
        } catch (NacosException | RuntimeException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }
}
