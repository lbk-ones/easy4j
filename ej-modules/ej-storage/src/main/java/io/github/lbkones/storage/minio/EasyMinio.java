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
package io.github.lbkones.storage.minio;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.io.IoUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.text.SP;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.Item;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletResponse;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 使用固定的端点和凭据访问 MinIO。每个实例按需创建并复用一个线程安全的客户端，
 * 不同配置的实例相互隔离。Spring 管理的实例随容器关闭，手动构建的实例须由调用方关闭。
 * 请求返回的对象流始终由调用方使用后关闭。
 */
@Slf4j
public class EasyMinio implements AutoCloseable {

    private final String url;
    private final String accessKey;
    private final String secretKey;
    private MinioClient minioClient;
    private boolean closed;

    /**
     * 从连接简写创建客户端包装，首次访问对象存储时才初始化 SDK。
     *
     * @param url 格式为端点@访问键:密钥的连接简写
     */
    public EasyMinio(String url) {
        this(url, null, null);
    }

    /**
     * 解析端点与凭据。未写协议时沿用 HTTP，简写中缺失的凭据从分项读取。
     *
     * @param url 端点地址或连接简写
     * @param accessKey 备用访问键，简写已提供时可为空
     * @param secretKey 备用密钥，简写已提供时可为空
     */
    public EasyMinio(String url, String accessKey, String secretKey) {
        ConnectionString connection = ConnectionString.parse(url).withDefaults(accessKey, secretKey);
        String endpoint = connection.url();
        if (StrUtil.isNotBlank(endpoint) && !(endpoint.startsWith("http://") || endpoint.startsWith("https://"))) {
            endpoint = "http://" + endpoint;
        }
        this.url = endpoint;
        this.accessKey = connection.username();
        this.secretKey = connection.password();
    }

    /**
     * 获取当前端点的共享客户端。首次使用时创建，关闭后不可再次获取。
     *
     * @return 可并发使用的客户端，调用方仅负责关闭请求返回的流
     * @throws IllegalStateException 工具已关闭
     */
    public synchronized MinioClient getMinioClient() {
        if (closed) {
            throw new IllegalStateException("MinIO 客户端已关闭");
        }
        if (minioClient == null) {
            minioClient = MinioClient.builder()
                    .endpoint(url)
                    .credentials(accessKey, secretKey)
                    .build();
        }
        return minioClient;
    }

    /**
     * 停止接收新请求并释放已创建的客户端。调用前应先等待在途请求和下载完成。
     * 没有使用过客户端时直接结束，重复关闭不会触发新的连接。
     *
     * @throws Exception SDK 关闭失败
     */
    @Override
    public synchronized void close() throws Exception {
        closed = true;
        if (minioClient != null) {
            minioClient.close();
            minioClient = null;
        }
    }

    /**
     * 获取已补齐协议、去除内联凭据的端点地址。
     *
     * @return 存储端点
     */
    public String getBaseUrl() {
        return url;
    }

    /**
     * 检查存储桶是否存在
     *
     * @param bucketName 存储桶名称
     * @return 是否存在
     */
    public boolean bucketExists(String bucketName) throws Exception {
        return getMinioClient().bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
    }


    /**
     * 为桶设置公开读策略
     * 允许匿名用户读取桶内所有对象，但禁止修改和删除
     *
     * @param bucketName 桶名称
     */
    public void setBucketPublicReadPolicy(String bucketName) throws Exception {
        if (!bucketExists(bucketName)) {
            return;
        }
        // 定义公开读的访问策略JSON
        String publicReadPolicy = "{\n" +
                "  \"Version\": \"2012-10-17\",\n" +
                "  \"Statement\": [\n" +
                "    {\n" +
                "      \"Effect\": \"Allow\",\n" +
                "      \"Principal\": \"*\",\n" +  // 所有用户（匿名用户）
                "      \"Action\": \"s3:GetObject\",\n" +  // 允许读取对象
                "      \"Resource\": \"arn:aws:s3:::" + bucketName + "/*\"\n" +  // 桶内所有对象
                "    }\n" +
                "  ]\n" +
                "}";

        try {
            // 应用策略到桶
            getMinioClient().setBucketPolicy(
                    SetBucketPolicyArgs.builder()
                            .bucket(bucketName)
                            .config(publicReadPolicy)
                            .build()
            );
        } catch (Exception e) {
            log.error("public policy error", e);
        }

    }


    /**
     * 创建存储桶
     *
     * @param bucketName 存储桶名称
     */
    public void createBucket(String bucketName) throws Exception {
        if (!bucketExists(bucketName)) {
            getMinioClient().makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            setBucketPublicReadPolicy(bucketName);
        }
    }

    /**
     * 上传文件,检查存储桶是否存在，不存在则创建公开桶
     *
     * @param bucketName 存储桶名称
     * @param file       文件
     * @param objectName 存储在MinIO中的文件名
     * @return 上传结果
     */
    public String uploadFile(String bucketName, MultipartFile file, String objectName) throws Exception {
        // 检查存储桶是否存在，不存在则创建
        createBucket(bucketName);

        try (InputStream inputStream = file.getInputStream()) {
            getMinioClient().putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, file.getSize(), -1)
                            .contentType(file.getContentType())
                            .build()
            );
            return SP.SLASH + bucketName + SP.SLASH + objectName;
        }
    }

    /**
     * 上传文件,检查存储桶是否存在，不存在则创建公开桶
     *
     * @param bucketName 存储桶名称
     * @param file       文件
     * @param objectName 存储在MinIO中的文件名
     * @return 上传结果
     */
    public String uploadFile(String bucketName, File file, String objectName) throws Exception {
        // 检查存储桶是否存在，不存在则创建
        createBucket(bucketName);
        try (InputStream inputStream = Files.newInputStream(file.toPath())) {
            getMinioClient().putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .stream(inputStream, file.length(), -1)
                            .contentType(Files.probeContentType(Paths.get(file.getAbsolutePath())))
                            .build()
            );
            return SP.SLASH + bucketName + SP.SLASH + objectName;
        }
    }

    /**
     * 上传文件（ InputStream 方式）,检查存储桶是否存在，不存在则创建
     *
     * @param bucketName  存储桶名称
     * @param inputStream 输入流
     * @param objectName  存储在MinIO中的文件名
     * @param contentType 文件类型
     * @return 上传结果
     */
    public String uploadFile(String bucketName, InputStream inputStream, String objectName, String contentType) throws Exception {
        createBucket(bucketName);

        getMinioClient().putObject(
                PutObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .stream(inputStream, -1, 10485760) // 10MB 分片
                        .contentType(contentType)
                        .build()
        );
        return SP.SLASH + bucketName + SP.SLASH + objectName;
    }

    /**
     * 下载文件（使用原始存储的文件名）
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @param response   响应对象
     */
    public void downloadFile(String bucketName, String objectName, HttpServletResponse response) throws Exception {
        downloadFile(bucketName, objectName, null, response);
    }

    /**
     * 下载文件
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @param response   响应对象
     */
    public void downloadFile(String bucketName, String objectName, String fileName, HttpServletResponse response) throws Exception {
        // 检查文件是否存在
        if (!existsObject(bucketName, objectName)) {
            throw new Exception("文件不存在");
        }

        try (InputStream stream = getMinioClient().getObject(
                GetObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .build())) {
            // 如果fileName为空，则从objectName就等于fileName
            if (fileName == null || fileName.trim().isEmpty()) {
                fileName = objectName;
            }

            // 设置响应头
            response.setHeader("Content-Disposition", "attachment;filename=" +
                    URLEncoder.encode(fileName, "UTF-8"));
            response.setContentType("application/octet-stream");

            IoUtil.copy(stream, response.getOutputStream(), 8092);

        } catch (IOException e) {
            throw new Exception("文件下载失败");
        }
    }

    /**
     * 删除文件
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @return 删除结果
     */
    public boolean deleteFile(String bucketName, String objectName) throws Exception {
        if (!existsObject(bucketName, objectName)) {
            return false;
        }

        getMinioClient().removeObject(
                RemoveObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .build()
        );
        return true;
    }

    /**
     * 列出存储桶中的所有文件
     *
     * @param bucketName 存储桶名称
     * @return 文件列表
     */
    public List<String> listFiles(String bucketName) throws Exception {
        List<String> fileList = new ArrayList<>();

        Iterable<Result<Item>> results = getMinioClient().listObjects(
                ListObjectsArgs.builder()
                        .bucket(bucketName)
                        .recursive(true)
                        .build()
        );

        for (Result<Item> result : results) {
            Item item = result.get();
            if (!item.isDir()) {
                fileList.add(item.objectName());
            }
        }

        return fileList;
    }

    /**
     * 获取文件详细信息
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @return 文件信息
     */
    public StatObjectResponse getFileInfo(String bucketName, String objectName) throws Exception {
        if (!existsObject(bucketName, objectName)) {
            return null;
        }

        return getMinioClient().statObject(
                StatObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectName)
                        .build()
        );
    }

    /**
     * 检查文件是否存在
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @return 是否存在
     */
    public boolean existsObject(String bucketName, String objectName) throws Exception {
        if (!bucketExists(bucketName)) {
            return false;
        }

        try {
            getMinioClient().statObject(
                    StatObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .build()
            );
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 获取私有桶下面的文件访问URL 最大七天
     *
     * @param bucketName 存储桶名称
     * @param objectName 存储在MinIO中的文件名
     * @param expires    过期时间（秒）
     * @return 访问URL
     */
    public String getPrivateObjectUrl(String bucketName, String objectName, int expires) throws Exception {
        if (!existsObject(bucketName, objectName)) {
            return null;
        }
        return getMinioClient().getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .method(Method.GET)
                        .bucket(bucketName)
                        .object(objectName)
                        .expiry(expires, TimeUnit.SECONDS)
                        .build()
        );
    }
}
