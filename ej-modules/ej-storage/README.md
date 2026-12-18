# ej-storage 文件存储

Easy4j 3.0.0 · Java 17。添加 `io.github.lbk-ones:ej-storage:3.0.0`，或在初始化器勾选「文件存储」。按需选择两层接口，可同时使用。

| 需求 | 入口 | 前提 |
| --- | --- | --- |
| 自定对象键、范围读取、分页、跨存储复制、签名直传 | [StorageManager](src/main/java/io/github/lbkones/storage/StorageManager.java) → [StorageBackend](src/main/java/io/github/lbkones/storage/StorageBackend.java) | 至少一个实例 |
| 生成文件 ID、保存元信息、提供固定地址 | [FileStorage](../ej-context/src/main/java/io/github/lbkones/context/api/storage/FileStorage.java) | 另需 Spring JDBC 和主库，HTTP 入口需 Servlet |

## 最小配置

```properties
easy4j.storage.url=local:${user.dir}/.easy4j-storage
```

`url` 创建名为 `default` 的实例。没有任何配置时不创建管理器、客户端或文件表。目录必须是独立绝对路径，例如 `local:D:/data/files`。本地目录可自动创建。NFS 先由系统挂载，应用只使用已有目录，不负责挂载或校验远程卷在线状态。使用专有目录并限制其他进程修改链接、文件和挂载点。

## 同时使用多个存储

```yaml
easy4j:
  storage:
    default-store: disk
    locations:
      disk: "local:${user.dir}/.easy4j-storage"
      nas: "nfs:/mnt/shared/files"
      archive: "minio:https://objects.example.com/archive?region=us-east-1@${ARCHIVE_AK}:${ARCHIVE_SK}"
    stores:
      assets:
        type: S3
        endpoint: https://s3.us-west-2.amazonaws.com
        bucket: example-assets
        region: us-west-2
        access-key: ${ASSETS_AK}
        secret-key: ${ASSETS_SK}
        # session-token: ${ASSETS_SESSION_TOKEN}
    metadata-enabled: true
    redirect-seconds: 300
```

- `url`、`locations` 和 `stores` 可混用。名称仅含字母、数字、下划线、连字符，长度 1～64，不能重复。仅一个实例时自动选用。多个实例默认查找 `default`，无此名称须指定 `default-store`。
- `stores.<名称>` 使用表中类型。目录填 `root`。云端填 `endpoint`（不含桶和查询参数）、`bucket`、`access-key`、`secret-key`。建议明确 `region`，部分厂商不允许自动查询桶区域。临时凭据另填 `session-token`，凭据过期前需更新并重启。
- 结构化参数 `virtual-host: true/false` 分别等价于 `style=virtual/path`。`list-v1: true` 等价于 `list=v1`，默认 v2。单个实例对应一个已有桶，模块不建桶、不改 ACL。
- 连接串含密钥，请用环境变量或密钥服务注入，不要写入日志。固定地址面向浏览器时端点也须对浏览器可达。

### 各提供方简写

把下列任一示例放入 `easy4j.storage.url` 或 `easy4j.storage.locations.<名称>`。云端格式为 `类型:https://端点/桶?region=区域&style=virtual&list=v2@访问键:密钥`。查询参数可省略，凭据分隔符是地址后的第一个 `@`，密钥保留后续字符。示例中的域名、区域和桶名须对应实际服务。

| 结构化类型 | 简写示例 | 寻址与注意事项 |
| --- | --- | --- |
| `LOCAL` | `local:/srv/app/files` | 禁止文件系统根目录 |
| `NFS` | `nfs:/mnt/share/uploads` | 挂载目录需允许临时文件和原子重命名 |
| `S3` | `s3:https://s3.us-west-2.amazonaws.com/my-bucket?region=us-west-2@${AK}:${SK}` | 由 SDK 选择寻址方式，可显式覆盖 |
| `MINIO` | `minio:https://minio.example.com:9000/my-bucket?region=us-east-1@${AK}:${SK}` | 默认路径式，填 API 端口 |
| `ALIYUN_OSS` | `oss:https://s3.oss-cn-hangzhou.aliyuncs.com/my-bucket?region=cn-hangzhou@${AK}:${SK}` | [阿里云 OSS](https://help.aliyun.com/zh/oss/developer-reference/compatibility-with-amazon-s3) 使用 S3 域名和虚拟主机式，也可写 `aliyun` |
| `TENCENT_COS` | `cos:https://cos.ap-guangzhou.myqcloud.com/photos-1250000000?region=ap-guangzhou@${AK}:${SK}` | [腾讯云 COS](https://cloud.tencent.com/document/product/436/41284) 默认虚拟主机式，桶名含 APPID，也可写 `tencent` |
| `QINIU` | `qiniu:https://s3.cn-east-1.qiniucs.com/my-space?region=cn-east-1@${AK}:${SK}` | [七牛云 Kodo](https://developer.qiniu.com/products/kodo/development-guidelines/aws-s3-compatible/0-s3-access-domainname) 默认路径式，填 S3 空间名 |
| `UNICOM_OSS` | `unicom:https://${UNICOM_HOST}/my-bucket?region=${UNICOM_REGION}@${AK}:${SK}` | [联通云 OSS](https://www.cucloud.cn/product/oss.html) 默认路径式，向所属资源池确认 S3 端点 |
| `KS3` | `ks3:https://${KS3_HOST}/my-bucket?region=${KS3_REGION}@${AK}:${SK}` | [金山云 KS3](https://docs.ksyun.com/documents/42909) 默认虚拟主机式，简写也接受 `k3s` |

云端复用 MinIO SDK 的 S3 签名 V4。厂商需开放对应 S3 接口，按需授予列举、读写、复制、删除和分片权限。端点仅支持列表 v1 时追加 `&list=v1`。虚拟主机式需桶子域可解析且证书匹配。原生厂商扩展、归档解冻和桶策略由各服务管理。

## 对象操作

注入 `io.github.lbkones.storage.StorageManager`，由 Spring 随应用关闭。手动构造的管理器由创建方关闭。`store(null)` 选默认实例，未知名称报错。以下片段在可抛出 `IOException` 的方法内使用，`manager` 为注入的管理器。

```java
var disk = manager.store("disk");
byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);
try (var input = new ByteArrayInputStream(bytes)) {
    disk.put("notes/a.txt", input, bytes.length, "text/plain");
}
try (var input = disk.open("notes/a.txt", 1, 3)) {
    byte[] part = input.readAllBytes();
}
manager.transfer("disk", "notes/a.txt", "archive", "notes/a.txt", false);
var signed = manager.store("archive").downloadUrl("notes/a.txt", 120);
```

| 方法 | 契约 |
| --- | --- |
| `names()`、`defaultStore()`、`store(name).type()` | 已配置实例名、默认名和提供方类型 |
| `put(key, input, size, contentType)` | 完整覆盖。`size ≥ 0` 读取指定字节数，短流失败。`-1` 读至末尾，云端按 8 MiB 分片。输入流由调用方关闭 |
| `stat(key)`、`exists(key)` | 未找到返回空 Optional 或 false。元信息含键、长度、修改时间、可选媒体类型和 ETag。目录按文件名推断媒体类型 |
| `open(key)`、`open(key, offset, length)` | 偏移从 0 开始，长度为正或 `-1` 读到结尾。调用方关闭返回流 |
| `list(prefix, after, limit)` | 包含子目录。首次游标传 null，下一页传上一页末项的 `key()`，不重复该项。每页 1～1000 条。本地会遍历目录 |
| `copy(from, to)`、`move(from, to)` | 同实例复制或移动，禁止指向同一对象 |
| `manager.transfer(fromStore, fromKey, toStore, toKey, move)` | 跨实例流式传输。移动在目标成功后删源，删除失败时两份均可能存在 |
| `delete(key)`、`deleteAll(keys)` | 幂等删除。批量先校验和去重，收集失败并通过 `IOException` 和 `getSuppressed()` 报告 |
| `uploadUrl(key, seconds)`、`downloadUrl(key, seconds)` | 云端返回签名 PUT / GET 地址，有效期 1～604800 秒。目录返回空 Optional。浏览器跨域直传还需桶 CORS |

对象键用 `/` 分层，UTF-8 最多 1024 字节。禁止绝对路径、空段、`.`、`..`、反斜线、冒号、控制符、保留设备名和 `.ej-upload-` 临时前缀。跨实例移动没有分布式事务，请避免并发覆盖同一源，特别是不同域名实际映射到同一个桶的情况。直传和直接操作对象均不写文件表。为托管文件保留 `managed/` 前缀。

## 托管文件和固定地址

服务实现注册到当前 `Easy4jContext`，业务模块只需依赖 `ej-context` 的 `io.github.lbkones.context.api.storage.FileStorage`。可直接注入接口，或从已注入的 `Easy4jContext context` 取用。

```java
var files = context.get(FileStorage.class);
byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);
try (var input = new ByteArrayInputStream(bytes)) {
    var file = files.upload(null, "a.txt", "text/plain", input,
            bytes.length, FileStorage.Visibility.PUBLIC);
    String id = file.id();
    String path = file.url();
    try (var download = files.open(id)) {
        byte[] content = download.readAllBytes();
    }
}
```

- `upload` 分配新 ID。原名不含路径且最多 255 字符，媒体类型填 `type/subtype`，省略则用 `application/octet-stream`。传入精确非负长度，短流或超长均失败。`StoredFile` 提供 `id/store/name/contentType/size/sha256/createdAt/url`，时间为毫秒。
- `find(id)` 只返回可用记录，`open(id)` 返回需关闭的流。`delete(id)` 同时清理对象和记录，不存在时返回 false。内部接口由调用方负责鉴权，`PRIVATE` 的 `url()` 为 null。
- `PUBLIC` 返回 `/e4j/files/{32位小写十六进制ID}`，部署到子路径时在前面补应用上下文。GET / HEAD 返回 302。云端每次生成临时 GET 地址，默认 300 秒。目录跳转到同前缀的 `/{id}/content`，图片可内联，其余文件按附件下载。私有、未知或已删除的 ID 均返回 404。已发出的云端签名由存储端执行到期策略。
- 主库启用后经 `ej-db-access` 的 DynamicDDL 创建 [sys_storage_file](src/main/java/io/github/lbkones/storage/StorageFileRecord.java)，记录存储名、对象键、文件属性、公开标记和状态。更换同名实例的根目录或桶前先迁移对象。`easy4j.disabled.db.autoddl=true` 时需预建表，`easy4j.storage.metadata-enabled=false` 或无主库时只提供对象操作。
- 上传先登记 `UPLOADING`，校验成功才发布 `READY`。删除先标为 `DELETING`，失败可按 ID 重试。元数据独立提交，业务回滚时应补偿删除新文件，替换时在提交后清理旧文件。进程中断后先核对陈旧的上传记录与实际对象，确认没有进行中的任务再清理。

## 控制台管理

启用 [ej-console 的文件存储管理](../ej-console/README.md#文件存储管理) 后，可按实例浏览、上传、预览、下载及删除托管文件，并复制公开文件的固定地址。页面使用内置 `ManagedFileStorage`，需要主库及文件元数据表。

管理路径相对于 `/e4j/console/api/storage`，沿用控制台 HTTP Basic 认证。POST 需同源请求及 `X-Storage-Admin: 1`。查询参数使用 UTF-8 URL 编码。

| 请求 | 参数和返回值 |
| --- | --- |
| `GET` | 可选 `store`、文件名片段 `name` 和从 1 开始的 `page`。返回实例名、类型和文件分页，每页最多 20 条，同时受控制台分页上限限制 |
| `POST /upload` | 指定 `store`、`name`、`type`（媒体类型）和 `visibility=PRIVATE` 或 `PUBLIC`。正文为 `application/octet-stream`，要求明确的 Content-Length，返回文件快照 |
| `GET /file` | 指定 `store`、`id`，以附件形式下载 |
| `POST /delete` | 指定 `store`、`id`，删除成功返回 `{"deleted":true}`。清理失败可按原参数重试 |

## 兼容 EasyMinio

使用原工具时单独配置下列参数，可与命名存储同时启用。

```properties
easy4j.minio-url=https://store:9000
easy4j.minio-access-key=${MINIO_ACCESS_KEY}
easy4j.minio-secret-key=${MINIO_SECRET_KEY}
```

Servlet 应用在端点和两项凭据齐全时装配 `EasyMinio`。也可使用 `端点@访问键:密钥` 简写。容器退出时关闭客户端，手动创建的实例由调用方关闭。

`io.github.lbkones.storage.minio.EasyMinio` 的 `bucketName` 指存储桶，`objectName` 指桶内对象名。

**权限提醒**　`createBucket` 新建桶时会尝试设置公开读。上传前确认桶和策略。`setBucketPublicReadPolicy` 允许匿名读取桶内全部对象，不授予写入和删除权限。

| 操作 | 方法与返回值 |
| --- | --- |
| 客户端 | `getMinioClient()` 返回 `MinioClient` |
| 桶 | `bucketExists(bucketName)` 返回布尔值，`createBucket(bucketName)` 按需建桶 |
| 上传 | `uploadFile(bucketName, file, objectName)` 接受 `MultipartFile` 或 `File`。流用 `uploadFile(bucketName, inputStream, objectName, contentType)`。均返回字符串 |
| 下载 | `downloadFile(bucketName, objectName, response)` 写入 `HttpServletResponse`。需要指定文件名时，在 `response` 前传 `fileName` |
| 删除 | `deleteFile(bucketName, objectName)` 返回布尔值 |
| 查询 | `listFiles(bucketName)` 返回 `List<String>`。`existsObject(bucketName, objectName)` 检查存在性。`getFileInfo(bucketName, objectName)` 返回 `StatObjectResponse` |
| 私有对象链接 | `getPrivateObjectUrl(bucketName, objectName, expires)` 返回 URL，`expires` 按秒计，最长 7 天 |
