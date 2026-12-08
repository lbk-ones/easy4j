package easy4j.infra.rpc.enums;

import easy4j.infra.rpc.codec.RpcDecoder;
import easy4j.infra.rpc.exception.DecodeRpcException;
import lombok.Getter;

/**
 * 消息类型
 *
 * @author bokun
 * @since 2.0.1
 */
@Getter
public enum FrameType {
    /**
     * 空闲连接存活探测。
     */
    REQUEST_HEART((byte) 2, "心跳请求"),
    /**
     * 空闲连接探测应答。
     */
    RESPONSE_HEART((byte) 4, "心跳回复"),
    /**
     * V1 带调用元数据的请求。
     */
    CALL_REQUEST((byte) 5, "调用请求"),
    /**
     * V1 带序列化器标识的正常响应。
     */
    CALL_RESPONSE((byte) 6, "调用响应"),
    /**
     * V1 使用固定 JSON 编码的框架错误。
     */
    CALL_ERROR((byte) 7, "调用错误");
    private final byte frameType;
    private final String frameTypeDesc;

    FrameType(byte frameType, String frameTypeDesc) {
        this.frameType = frameType;
        this.frameTypeDesc = frameTypeDesc;
    }

    public static FrameType getByFrameType(byte frameType){
        for (FrameType value : FrameType.values()) {
            byte frameType1 = value.getFrameType();
            if(frameType == frameType1){
                return value;
            }
        }
        return null;
    }

}
