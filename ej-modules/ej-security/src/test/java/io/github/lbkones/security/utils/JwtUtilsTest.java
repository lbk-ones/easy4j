package io.github.lbkones.security.utils;

import io.github.lbkones.pure.crypto.JwtUtil;
import io.jsonwebtoken.security.WeakKeyException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用独立的 HS256 读写入口核对 JJWT 与 Jackson 3 的适配，无需启动外部身份服务。
 */
class JwtUtilsTest {
    private static final byte[] KEY = "test-only-signing-key-32-characters".getBytes(StandardCharsets.UTF_8);
    private final JwtUtils jwt = new JwtUtils(Base64.getEncoder().encodeToString(KEY));

    /**
     * 验证用户名及签名可读，时间字段必须为秒级数值，不能套用业务长整数的字符串规则。
     */
    @Test
    void generatesNumericDatesAndVerifiesSubject() {
        String token = jwt.generateToken("测试账号");
        assertTrue(jwt.validateToken(token));
        assertEquals("测试账号", jwt.getUsernameFromToken(token));
        JsonMapper json = JsonMapper.shared();
        byte[] payload = JwtUtil.verifyHs256(token, KEY, header -> json.readTree(header).path("alg").stringValue());
        assertNotNull(payload);
        var claims = json.readTree(payload);
        assertTrue(claims.path("iat").isIntegralNumber());
        assertTrue(claims.path("exp").isIntegralNumber());
        assertEquals(86400, claims.path("exp").longValue() - claims.path("iat").longValue());
    }

    /**
     * 错误密钥、过期声明、重复字段和非法 JSON 都不能产生合法身份。
     */
    @Test
    void rejectsUntrustedOrInvalidInput() {
        assertThrows(WeakKeyException.class, () -> new JwtUtils("dGVzdA=="));
        assertFalse(jwt.validateToken(null));
        assertFalse(jwt.validateToken("invalid"));
        var other = new JwtUtils(Base64.getEncoder().encodeToString(new byte[32]));
        assertFalse(jwt.validateToken(other.generateToken("test")));
        for (String claims : new String[]{
                "{\"sub\":\"old\",\"exp\":1}",
                "{\"sub\":\"first\",\"sub\":\"second\"}",
                "{\"sub\":}"}) {
            assertFalse(jwt.validateToken(JwtUtil.signHs256(claims.getBytes(StandardCharsets.UTF_8), KEY)));
        }
    }
}
