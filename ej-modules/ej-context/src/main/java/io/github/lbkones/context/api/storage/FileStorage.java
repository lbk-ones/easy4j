package io.github.lbkones.context.api.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * 由存储模块注册到当前 Easy4jContext 的托管文件服务。调用方负责业务鉴权，
 * 只有明确公开的文件可匿名访问。实现可并发使用，资源由所属容器关闭。
 */
public interface FileStorage {
    /**
     * 公开文件的固定相对路径，使用方在前面补充应用上下文路径。
     */
    String URL_PREFIX = "/e4j/files/";

    /**
     * 文件可见性。私有文件仅允许通过内部服务读取。
     */
    enum Visibility {
        PRIVATE, PUBLIC
    }

    /**
     * 分配新标识，上传数据并登记元信息。不得将用户文件名用作存储路径。
     *
     * @param store 实例名称，为空时使用默认实例
     * @param name 文件原名，最多 255 个字符
     * @param contentType 媒体类型，为空时使用 application/octet-stream
     * @param source 由调用方关闭的输入流
     * @param size 精确字节数，允许为零
     * @param visibility 必填可见性，公开文件可凭固定地址访问
     * @return 仅在登记与写入均完成后返回文件快照
     * @throws IOException 读取、写入或长度校验失败
     */
    StoredFile upload(String store, String name, String contentType, InputStream source,
                      long size, Visibility visibility) throws IOException;

    /**
     * 查询已完成上传且未删除的文件。
     *
     * @param id 文件标识
     * @return 文件快照，不存在或处理中返回空
     */
    Optional<StoredFile> find(String id);

    /**
     * 在服务内部打开文件，不受匿名可见性限制。
     *
     * @param id 文件标识
     * @return 由调用方关闭的输入流
     * @throws IOException 文件不存在或存储读取失败
     */
    InputStream open(String id) throws IOException;

    /**
     * 先撤销固定地址，再移除对象和元信息。发生存储异常时可按相同标识重试。
     *
     * @param id 文件标识
     * @return 已处理删除时为真，不存在时为假
     * @throws IOException 存储删除失败
     */
    boolean delete(String id) throws IOException;
}
