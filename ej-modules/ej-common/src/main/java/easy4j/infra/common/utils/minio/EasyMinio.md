# EasyMinio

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
