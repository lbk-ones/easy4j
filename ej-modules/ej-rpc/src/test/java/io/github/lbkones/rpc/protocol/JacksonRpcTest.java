package io.github.lbkones.rpc.protocol;

import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从 RPC 工厂入口验证 Jackson 3 编解码器，覆盖无类型参数、真实二进制和错误帧。
 */
class JacksonRpcTest {

    /**
     * 非 UTF-8 字节必须双向按 Base64 处理。金额保留精度，长整数和时间按约定写入。
     */
    @Test
    void keepsArbitraryBinaryAndDecimalPrecision() {
        var codec = SerializableFactory.getJackson();
        byte[] binary = {0, (byte) 0xff, (byte) 0x80};
        assertArrayEquals(binary, codec.deserializable(codec.serializable(binary), byte[].class));
        var amount = new BigDecimal("1234567890123456789.00000000100");
        var data = Map.of("amount", amount, "timestamp", LocalDateTime.of(2024, 2, 29, 12, 0),
                "id", Long.MAX_VALUE, "binary", binary);
        var frame = codec.serializable(data);
        var parsed = codec.deserializable(frame, Map.class);
        assertEquals(amount, parsed.get("amount"));
        assertEquals("2024-02-29 12:00:00", parsed.get("timestamp"));
        assertEquals(Long.toString(Long.MAX_VALUE), parsed.get("id"));
        assertArrayEquals(binary, (byte[]) SerializableFactory.convertJson(parsed.get("binary"), byte[].class));
    }

    /**
     * 空引用不生成帧。损坏或拼接的帧使用 RPC 异常报告并保留原始解析原因。
     */
    @Test
    void rejectsMalformedAndConcatenatedFrames() {
        var codec = SerializableFactory.getJackson();
        assertNull(codec.serializable(null));
        for (String frame : new String[]{"{", "{}{}"}) {
            var error = assertThrows(RpcException.class,
                    () -> codec.deserializable(frame.getBytes(StandardCharsets.UTF_8), Map.class));
            assertInstanceOf(JacksonException.class, error.getCause());
        }
    }
}
