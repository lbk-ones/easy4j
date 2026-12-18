package io.github.lbkones.storage;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;

/**
 * 仅在使用内置托管文件服务的 Servlet 应用开放固定文件地址。没有上传、删除或枚举端点。
 */
@AutoConfiguration(after = StorageMetadataConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(ManagedFileStorage.class)
public class StorageWebConfiguration {

    /**
     * 注册固定前缀，不覆盖已有 MVC 业务路径。
     *
     * @param storage 当前容器的托管文件服务
     * @return 由 Servlet 容器管理生命周期的只读入口
     */
    @Bean
    public ServletRegistrationBean<FileRedirectServlet> storageFileServlet(ManagedFileStorage storage) {
        return new ServletRegistrationBean<>(new FileRedirectServlet(storage), ManagedFileStorage.URL_PREFIX + "*");
    }
}
