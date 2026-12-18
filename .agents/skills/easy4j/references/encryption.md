# ej-encryption 接口加解密与字段脱敏

示例基于 Easy4j 3.0.0、Java 17。先核对 `io.github.lbk-ones:ej-encryption` 实际版本、Servlet MVC、密钥来源和客户端协议。签名、摘要等通用工具见 [ej-pure](utilities.md)。

## 先确定需要的处理

启动类同时使用 `@Easy4JStarter` 和 `io.github.lbkones.encryption.annotation.EnableEasy4jEncryption` 导入配置与工具。仅 Servlet 应用开启 `easy4j.encryption.enabled=true` 后装配请求过滤器和响应处理器，WebFlux 不适用。

| 使用场景 | enabled | disabled-api-enc | HTTP 行为 |
| --- | --- | --- | --- |
| 默认关闭 | false | true | 不装配过滤器和响应处理器 |
| 仅响应字段脱敏 | true | true | 明文请求，保留原响应结构。使用默认提供者，无需设置密钥 |
| JSON 整体加解密和脱敏 | true | false | 请求解密后进入 Controller，响应先脱敏再封装为密文 |

完整模式下从受控来源注入 `ORDER_RSA_PRIVATE_KEY`，测试密钥运行时生成。禁止记录私钥、完整连接和明文报文。

```properties
easy4j.encryption.enabled=true
easy4j.encryption.disabled-api-enc=false
easy4j.encryption.encryption-type=rsa-private
easy4j.encryption.private-key=${ORDER_RSA_PRIVATE_KEY}
easy4j.encryption.rsa-block-size=256
easy4j.encryption.skip-list=com.example.orders.health.,com.example.orders.download.
```

等价 YAML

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

- `EjSysProperties.getEncryption()` 返回 `ApiEncryptionProperties`。内置 `rsa-private`（默认）和 `rsa-public`。`rsa` 未注册，名称错误可能导致解密失败或响应直接放行。
- 服务端用 PKCS#8 私钥，客户端用对应 X.509 公钥，均为单行 DER Base64，去掉 PEM 头尾与换行。仅用私钥时省略 `public-key`。缺密钥可能原样返回，部署后须确认实际密文。
- `RSA/ECB/PKCS1Padding` 的 `rsa-block-size` 为密文块字节数。2048 位密钥填 `256`，自动扣除 11 字节，每块明文最多 245 字节。客户端拼接密文字节后整体 Base64。
- Boot 4.2 内置 RSA 和解密请求包装器用 UTF-8。旧版依赖 JVM 默认字符集，混用前核对旧端编解码均为 UTF-8，尤其是 Windows Java 17 节点。
- 私钥处理的响应可由任意对应公钥持有者还原，无法保证保密性。仍须 HTTPS 和业务鉴权。

## 接口与字段

设置 `Content-Type: application/json`、`Accept: application/json`。加密完整 JSON 后发送 `{"data":"<Base64>"}`。Controller 用 `@RequestBody` 接收明文，返回一次 `EasyResult.ok(view)`，勿重复加密。响应外层仅有 `data`，还原后读取业务 `code`、`message`、`data`。非 JSON、空请求体、文件和流式响应须单独验证或排除。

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

- `13812348000` 显示为 `138****8000`。`prefixLength`、`suffixLength` 默认 0，`padding` 默认 `*`。保留长度之和达到或超过原长会返回原值，敏感短值须另设策略。
- 脱敏原地修改带注解的 String 字段，普通 Map 字符串值无字段注解。用独立响应模型，勿复用实体或共享缓存对象。
- Controller 或方法上的 `io.github.lbkones.encryption.annotation.NoEncrypt` 及 `skip-list` 均跳过解密、加密和自动脱敏。明文接口可手动调用 `MaskingUtil.maskFields(view)`。列表按 Controller 全限定类名前缀匹配，内置排除 `easy4j.`、`io.github.lbkones.`、Druid、Knife4j、Springdoc、Boot Admin 和 Actuator。
- 实现 `io.github.lbkones.encryption.provider.EncryptionProvider`，在同名 `META-INF/services` 文件登记实现全名。`getName()` 对应 `encryption-type`。SPI 和静态工厂复用实例，禁止保存请求状态。

## 联调验证

运行 [MVC 回归测试](../../../../ej-modules/ej-encryption/src/test/java/io/github/lbkones/encryption/example/EncryptionMvcTest.java)，覆盖无密钥仅脱敏、长报文双向分块、公钥还原、首条为空后继续脱敏和 `@NoEncrypt`。解密失败先检查密钥对、块大小、字符集、请求头和外层 `data` 字段。

```text
mvn -pl :ej-encryption -am test "-Dtest=EncryptionMvcTest,DecryptionFilterTest,RsaEncryptionProviderTest,MaskingUtilTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
