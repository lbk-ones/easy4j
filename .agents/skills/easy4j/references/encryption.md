# ej-encryption 接口加解密与字段脱敏

以下示例按本仓 Easy4j 2.1.7、Java 17 的实现验证。接入前检查应用实际解析的 `io.github.lbk-ones:ej-encryption` 版本、Servlet MVC、密钥来源和客户端协议。工程内的签名、摘要和普通密码学工具选用 [ej-pure](utilities.md)，接口协议使用本模块。

## 先确定需要的处理

在应用启动类上添加 `io.github.lbkones.encryption.annotation.EnableEasy4jEncryption`，与 `@Easy4JStarter` 一起使用。它导入配置和运行时工具。只有 Servlet 应用且 `easy4j.encryption.enabled=true` 才装配请求过滤器与响应处理器。WebFlux 不走此路径。

| 使用场景 | enabled | disabled-api-enc | HTTP 行为 |
| --- | --- | --- | --- |
| 默认关闭 | false | true | 不装配过滤器和响应处理器 |
| 仅响应字段脱敏 | true | true | 明文请求，保留原响应结构。使用默认提供者，无需设置密钥 |
| JSON 整体加解密和脱敏 | true | false | 请求解密后进入 Controller，响应先脱敏再封装为密文 |

完整模式下服务端配置如下。用受控的密钥来源提供 `ORDER_RSA_PRIVATE_KEY`，测试密钥在运行时生成。不要把私钥、完整连接或明文报文写入日志。

```properties
easy4j.encryption.enabled=true
easy4j.encryption.disabled-api-enc=false
easy4j.encryption.encryption-type=rsa-private
easy4j.encryption.private-key=${ORDER_RSA_PRIVATE_KEY}
easy4j.encryption.rsa-block-size=256
easy4j.encryption.skip-list=com.example.orders.health.,com.example.orders.download.
```

等价 YAML 写法如下。

```yaml
easy4j:
  encryption:
    enabled: true
    disabled-api-enc: false
    encryption-type: rsa-private
    private-key: "${ORDER_RSA_PRIVATE_KEY}"
    rsa-block-size: 256
    skip-list: "com.example.orders.health.,com.example.orders.download."
```

- `EjSysProperties.getEncryption()` 的类型为 `ApiEncryptionProperties`。缺省提供者为 `rsa-private`，另一个内置提供者为 `rsa-public`。`rsa` 没有注册。名称不匹配可能使请求解密报错或响应直接放行。
- 服务端使用 PKCS#8 私钥 DER 的单行 Base64，客户端使用对应的 X.509 公钥 DER 的 Base64。移除 PEM 头尾与换行。服务端只用私钥时省略 `public-key`。内置提供者缺少密钥时可能原样返回输入，部署验证应检查真实密文。
- 本版本使用 `RSA/ECB/PKCS1Padding`。`rsa-block-size` 表示密文块字节数，2048 位密钥写 `256`，实现自行扣除 11 字节，明文每块至多 245 字节。客户端将各块密文字节拼接后整体 Base64。本仓 Boot 4.2 分支的内置 RSA 实现和解密请求包装器显式使用 UTF-8。旧版依赖 JVM 默认字符集，混合部署前应核对旧端编解码均为 UTF-8，尤其是 Windows 上的 Java 17 节点。
- 响应由私钥处理，任何持有对应公钥的客户端都能还原。继续使用 HTTPS 和业务鉴权，不依赖该响应封装提供保密性。

## 接口与字段

请求用 `Content-Type: application/json` 和 `Accept: application/json`。完整请求 JSON 按约定加密后，HTTP 请求体为 `{"data":"<Base64>"}`。Controller 按明文 `@RequestBody` 参数接收，正常返回一次 `EasyResult.ok(view)`。响应外层同样只有 `data`，客户端还原后才读取业务 `code`、`message`、`data`。不要在 Controller 再次手工加密。非 JSON 请求、空请求体、文件和流式响应需分别验证或排除。

```java
import io.github.lbkones.encryption.annotation.MaskField;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 独立的联系信息响应，在本次请求中脱敏后返回。
 */
@Getter
@Setter
@Schema(description = "联系方式")
public class ContactView {
    @Schema(description = "手机号码")
    @MaskField(prefixLength = 3, suffixLength = 4)
    private String phone;
}
```

- `13812348000` 返回 `138****8000`。`prefixLength`、`suffixLength` 默认都是 0，`padding` 默认 `*`。当保留长度之和大于等于字符串长度时，原值直接返回。对短值敏感的字段需单独定义显示策略。
- 脱敏原地修改对象，返回独立响应模型，避免复用实体或共享缓存对象。仅处理标记的 String 字段。普通 Map 的字符串值没有字段注解。
- `io.github.lbkones.encryption.annotation.NoEncrypt` 可以放在 Controller 或方法上。它和 `skip-list` 会同时跳过请求解密、响应加密及响应自动脱敏。需要明文且仍要脱敏的排除接口可先调用 `MaskingUtil.maskFields(view)`。配置按 Controller 全限定类名前缀匹配，内置排除包含 `easy4j.`、`io.github.lbkones.`、Druid、Knife4j、Springdoc、Boot Admin 和 Actuator。
- 自定义算法实现 `io.github.lbkones.encryption.provider.EncryptionProvider`，通过同名 `META-INF/services` 文件登记实现全名。`getName()` 对应 `encryption-type`。提供者由 SPI 和静态工厂复用，不能保存请求级状态。

## 联调验证

运行 [MVC 回归测试](../../../../ej-modules/ej-encryption/src/test/java/com/example/encryption/EncryptionMvcTest.java)，覆盖无密钥仅脱敏、长报文双向分块、公钥还原、首条为空后继续脱敏和 `@NoEncrypt`。解密失败先检查密钥对、块大小、字符集、请求头和外层 `data` 字段。

```text
mvn -pl :ej-encryption -am test "-Dtest=EncryptionMvcTest,DecryptionFilterTest,RsaEncryptionProviderTest,MaskingUtilTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
