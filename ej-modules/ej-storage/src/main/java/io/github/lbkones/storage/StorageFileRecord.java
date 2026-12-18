package io.github.lbkones.storage;

import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import lombok.Data;

/**
 * 主库中的托管文件登记。对象键由随机文件编号派生，与原名、桶和签名域名解耦。
 * 每次上传占用一个不可复用的编号，只有 READY 可读取。
 */
@Data
@DDLTable(tableName = "sys_storage_file", comment = "托管文件元信息", indexes = {
        @DDLIndex(name = "ix_storage_state", keys = {"file_state", "created_at"})
})
public class StorageFileRecord {
    @DDLField(name = "file_id", isPrimary = true, dataLength = 32, isNotNull = true, comment = "对外文件标识")
    private String fileId;

    @DDLField(name = "store_name", dataLength = 64, isNotNull = true, comment = "命名存储")
    private String storeName;

    @DDLField(name = "object_key", dataLength = 128, isNotNull = true, comment = "存储内的相对对象键")
    private String objectKey;

    @DDLField(name = "original_name", dataLength = 255, isNotNull = true, comment = "展示用原文件名")
    private String originalName;

    @DDLField(name = "content_type", dataLength = 128, isNotNull = true, comment = "媒体类型")
    private String contentType;

    @DDLField(name = "file_size", isNotNull = true, comment = "文件字节数")
    private Long fileSize;

    @DDLField(name = "sha256", dataLength = 64, comment = "内容 SHA-256 摘要")
    private String sha256;

    @DDLField(name = "public_read", isNotNull = true, defInt = 0, comment = "允许固定地址匿名读取")
    private Integer publicRead;

    @DDLField(name = "file_state", dataLength = 16, isNotNull = true, comment = "上传中、可用或待删除")
    private String fileState;

    @DDLField(name = "created_at", isNotNull = true, comment = "登记时间，UTC 毫秒")
    private Long createdAt;
}
