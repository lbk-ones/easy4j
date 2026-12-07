package easy4j.infra.rpc.client;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.domain.FilterAttributes;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.enums.ExecutorPhase;
import easy4j.infra.rpc.enums.ExecutorSide;
import easy4j.infra.rpc.enums.RpcResponseStatus;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.filter.*;
import easy4j.infra.rpc.utils.Host;

/**
 * 在实际发送前后执行客户端过滤器。请求阶段完成后再解析目标地址，使过滤器补全的服务名也能用于查询直连配置。
 */
public class RpcClientWrapper extends AbstractRpcWrapper {
    private final RpcClient rpcClient;

    public RpcClientWrapper(RpcClient rpcClient) {
        this.rpcClient = rpcClient;
    }

    public RpcResponse sendRequestSync(RpcRequest rpcRequest, FilterAttributes filterAttributes) {
        return sendRequestSync(rpcRequest, null, filterAttributes);
    }

    public RpcResponse sendRequestSync(RpcRequest rpcRequest, Host host, FilterAttributes filterAttributes) {
        RpcFilterContext context = new DefaultRpcFilterContext();
        context.setExecutorSide(ExecutorSide.CLIENT);
        context.setExecutorPhase(ExecutorPhase.REQUEST_BEFORE);
        context.setRpcRequest(rpcRequest);
        context.setFilterAttributes(filterAttributes);
        RpcFilterNode firstFilterNode = getFirstFilterNode(context);
        RpcFilterChain chain = RpcFilterChain.build(firstFilterNode);
        chain.invoke(context);
        if (context.isInterrupted() && context.getRpcResponse() != null) {
            return context.getRpcResponse();
        }
        RpcResponse response;
        try {
            if (context.getException() != null) {
                throw new RpcException(context.getException());
            }
            RpcRequest request = context.getRpcRequest();
            Host target = host == null ? determineHost(request, filterAttributes) : host;
            response = target == null && rpcClient.sendRequestBroadCast(request, filterAttributes)
                    ? RpcResponse.success(RpcResponse.ERROR_MSG_ID)
                    : rpcClient.sendRequestSync(request, target, filterAttributes);
        } catch (RuntimeException e) {
            response = RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.CLIENT_ERROR, e)
                    .setUnknownException(e);
        }
        context.setRpcResponse(response);
        context.setExecutorPhase(ExecutorPhase.RESPONSE_BEFORE);
        context.setException(null);
        chain.reset(firstFilterNode);
        chain.invoke(context);
        return context.getRpcResponse();
    }

    private Host determineHost(RpcRequest request, FilterAttributes attributes) {
        String url = attributes == null ? null : attributes.getUrl();
        if (StrUtil.isBlank(url) && StrUtil.isNotBlank(request.getServiceName())) {
            E4jRpcConfig.ReferenceUrl reference = rpcClient.getRpcConfig().getReference().get(request.getServiceName());
            if (reference != null) {
                url = reference.getUrl();
            }
        }
        return StrUtil.isBlank(url) ? null : new Host(url);
    }
}
