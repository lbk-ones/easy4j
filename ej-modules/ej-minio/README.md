# EasyMinio

添加 `io.github.lbk-ones:ej-minio:3.0.0`，或在初始化器中选中「MinIO 对象存储」。模块包含 SDK 与 OkHttp 的 JVM 实现，无需单独声明。

```properties
easy4j.minio-url=https://store:9000
easy4j.minio-access-key=${MINIO_ACCESS_KEY}
easy4j.minio-secret-key=${MINIO_SECRET_KEY}
```

Servlet 应用在端点和两项凭据齐全时装配 `EasyMinio`。也可使用 `端点@访问键:密钥` 简写。容器退出时关闭客户端，手动创建的实例由调用方关闭。

`easy4j.infra.common.utils.minio.EasyMinio` 的 `bucketName` 指存储桶，`objectName` 指桶内对象名。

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
