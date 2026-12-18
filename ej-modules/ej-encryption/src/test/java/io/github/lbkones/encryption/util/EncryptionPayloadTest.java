package io.github.lbkones.encryption.util;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.crypto.SecureUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 核对加密前的业务 JSON 和调用方基于该报文生成的认证码。
 * 固定样本仅用于跨版本验证，接口的 RSA 封装不增加认证码字段。
 */
class EncryptionPayloadTest {

    /**
     * 在相同字段顺序下，长整数、小数、时间、中文和空字段必须保持原始字节。
     * 任何影响小数位数的重新序列化都应使原始认证码失效。
     */
    @Test
    void retainsSignedPayloadBytes() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", 9_007_199_254_740_993L);
        payload.put("total", new BigDecimal("0.0000001200"));
        payload.put("issued", LocalDateTime.of(2024, 2, 29, 23, 59, 58));
        payload.put("note", "订单".getBytes(StandardCharsets.UTF_8));
        payload.put("extra", null);
        /*
         * 文本和字节两个入口均与固定报文比较，避免读写两端一起变化掩盖不兼容。
         * 认证码由独立的 HMAC-SHA256 实现按下方 UTF-8 文本计算。
         */
        String expected = """
                {"id":"9007199254740993","total":0.0000001200,"issued":"2024-02-29 23:59:58","note":"订单","extra":null}""";
        byte[] bytes = JacksonUtil.getMapperWithNulls().writeValueAsBytes(payload);
        assertEquals(expected, JacksonUtil.toJsonContainNull(payload));
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), bytes);
        var mac = SecureUtil.hmacSha256("easy4j-compat-test-key-with-32-bytes".getBytes(StandardCharsets.UTF_8));
        assertEquals("42668ee1ab50510e28d6c21e98cb0af518a17c6f4f76ab6531d791719f000d1a", mac.digestHex(bytes));
        payload.put("total", new BigDecimal("0.00000012"));
        assertFalse(mac.verifyDigest(JacksonUtil.getMapperWithNulls().writeValueAsBytes(payload), mac.digest(bytes)));
    }
}
