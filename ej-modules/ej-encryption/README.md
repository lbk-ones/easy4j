# ej-encryption

为 Servlet MVC 提供 JSON 解密、响应脱敏和加密。参见[配置优先级与排除规则](../../.agents/skills/easy4j/references/encryption.md)。

## 引入与启用

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-encryption</artifactId>
    <version>3.0.0</version>
</dependency>
```

启动类添加 `io.github.lbkones.encryption.annotation.EnableEasy4jEncryption`。默认 `easy4j.encryption.enabled=false`。

- 仅脱敏时开启 `easy4j.encryption.enabled=true`，保留 `disabled-api-enc=true`，无需密钥。
- 双向处理示例使用 RSA-2048 私钥。

```properties
easy4j.encryption.enabled=true
easy4j.encryption.disabled-api-enc=false
easy4j.encryption.encryption-type=rsa-private
easy4j.encryption.private-key=${ORDER_RSA_PRIVATE_KEY}
easy4j.encryption.rsa-block-size=256
```

## 客户端和服务端约定

1. 客户端按 UTF-8 编码业务 JSON，用公钥和 `RSA/ECB/PKCS1Padding` 分块处理。`rsa-block-size` 默认每块密文 256 字节，对应明文最多 245 字节。密文拼接后整体 Base64。
2. `Content-Type` 和 `Accept` 均设 `application/json`，发送 `{"data":"<Base64>"}`。过滤器解密后，Controller 用 `@RequestBody` 接收。
3. Controller 返回 `EasyResult.ok(view)`。先脱敏，完整模式再用私钥处理 JSON 并封装 `data`，客户端用公钥还原。仅脱敏模式保留原结构。

持有公钥即可还原响应，仍需 HTTPS 和业务鉴权。缺少密钥时可能原样返回输入。Boot 4.2.0 内置提供者采用 UTF-8，旧版使用 JVM 默认字符集。混用前统一编码并用中文长报文验证双向解密。

### 密钥和提供者

内置名称为 `rsa-private` 和 `rsa-public`。`private-key` 使用 PKCS#8 私钥 DER 的单行 Base64，`public-key` 使用 X.509 公钥 DER 的单行 Base64。服务端只用私钥时省略公钥项。不要将 PEM 文本整体二次编码。

测试时可在内存中生成配对密钥。生产环境使用受控密钥来源，不在日志中输出私钥。

```java
var keys = RsaKeyGenerator.generateKeyPair(2048);
String privateKey = RsaKeyGenerator.getPrivateKeyBase64(keys);
String publicKey = RsaKeyGenerator.getPublicKeyBase64(keys);
```

自定义算法实现 `io.github.lbkones.encryption.provider.EncryptionProvider`，在 `META-INF/services/io.github.lbkones.encryption.provider.EncryptionProvider` 中登记实现类全名。模块初始化时为提供者设置密钥，使用 `getName()` 的返回值注册。配置 `encryption-type` 时填入相同名称。手动注册可调用 `EncryptionProviderFactory.register(name, provider)`，提供者会在进程内共享。

## 字段脱敏与接口排除

在独立的响应模型中使用 `io.github.lbkones.encryption.annotation.MaskField`。

```java
@MaskField(prefixLength = 3, suffixLength = 4)
private String phone;
```

- `13812348000` 输出 `138****8000`。默认两端各保留 0 位，`padding` 为 `*`。保留位数之和大于等于原长度时返回原值。
- `MaskingUtil.maskFields(view)` 原地处理对象，包括集合、数组和映射值中的对象。避免直接传入共享缓存或持久化实体。单个字符串可用 `MaskingUtil.maskString(phone, 3, 4, "*")`。
- Controller 类或方法上的 `@NoEncrypt` 会同时跳过请求解密、响应加密和自动脱敏。`easy4j.encryption.skip-list` 使用逗号分隔的 Controller 全限定类名前缀，内置排除包含 `easy4j.` 和 `io.github.lbkones.`。下载、流式接口和非 JSON 接口应单独验证。
- 需要手动封装时，`EncryptionUtil.encryptObject(view, provider, true)` 返回 `EncryptedResponse`。解密使用 `EncryptionUtil.decryptObject(new EncryptedRequest(data), ContactView.class, provider)`。请求和响应包装类均无泛型参数。已启用自动处理的接口只返回业务对象。

## 可运行示例

[MVC 测试](src/test/java/io/github/lbkones/encryption/example/EncryptionMvcTest.java) 包含 Controller、明文排除、仅脱敏模式和长报文双向验证。可在仓库根目录运行。

```text
mvn -pl :ej-encryption -am test "-Dtest=EncryptionMvcTest,DecryptionFilterTest,RsaEncryptionProviderTest,MaskingUtilTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
