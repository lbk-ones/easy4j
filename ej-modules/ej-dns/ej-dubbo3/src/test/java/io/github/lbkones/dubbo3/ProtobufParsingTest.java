package io.github.lbkones.dubbo3;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.DiscardUnknownFieldsParser;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import org.apache.dubbo.triple.TripleWrapper.TripleRequestWrapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 用 Dubbo 的 Triple 请求验证运行时 Protobuf 对未知分组的递归限制。
 * 仅解析内存中的小消息，不启动服务或修改全局解析设置。
 */
class ProtobufParsingTest {

    /**
     * 丢弃未知分组时，恰好达到上限的请求应保留已知字段，超过上限则应拒绝解析。
     *
     * @throws InvalidProtocolBufferException 合法的请求在边界内解析失败时抛出
     */
    @Test
    void respectsRecursionLimitWhenDiscardingUnknownGroups() throws InvalidProtocolBufferException {
        var request = TripleRequestWrapper.newBuilder().setSerializeType("hessian2").build();
        var parser = DiscardUnknownFieldsParser.wrap(TripleRequestWrapper.parser());
        assertEquals(request, parser.parseFrom(request.toByteArray()));

        /*
         * CVE-2024-7254 涉及跳过未知分组时未检查递归深度。
         * 同一条消息只嵌套两层，分别设置两个局部上限，避免依赖线程栈大小。
         */
        var fields = UnknownFieldSet.getDefaultInstance();
        for (int i = 0; i < 2; i++) {
            var group = UnknownFieldSet.Field.newBuilder().addGroup(fields).build();
            fields = UnknownFieldSet.newBuilder().addField(10, group).build();
        }
        byte[] encoded = request.toBuilder().setUnknownFields(fields).build().toByteArray();
        var atLimit = CodedInputStream.newInstance(encoded);
        atLimit.setRecursionLimit(2);
        assertEquals(request, parser.parseFrom(atLimit));

        var overLimit = CodedInputStream.newInstance(encoded);
        overLimit.setRecursionLimit(1);
        assertThrows(InvalidProtocolBufferException.class, () -> parser.parseFrom(overLimit));
    }
}
