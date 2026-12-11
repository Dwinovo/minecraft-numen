package com.dwinovo.numen.mcp.client;

import com.dwinovo.numen.mcp.protocol.ProtocolVersion;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import com.dwinovo.numen.mcp.rpc.RpcPeer;
import com.google.gson.JsonPrimitive;

import java.io.IOException;

/**
 * 客户端到一台服务器的传输,现在只有 Streamable HTTP 一种({@link HttpClientTransport})。
 * 只管把消息送过去、把对方的消息交回来;协议(握手、编号、撤回)在 {@link McpClient} 与 {@link RpcPeer}。
 *
 * <p>TODO(control 0037):规范里的另一种传输 stdio(把服务器当子进程起,经标准输入输出收发)现在不做。发布平台的自动审核
 * (CurseForge)把任何启动外部进程的类判为处理失败、转人工审核,所以 Numen 里没有启动进程的代码。要加回来,先和平台把这条路说通,
 * 再写成本接口的第二个实现:条目({@link McpServerSpec})加上命令、参数、环境变量,{@link McpLink} 按条目选传输,
 * 连接断了(子进程退出)要有一个让还在等的请求全部失败的回调。别处不用动。
 */
public interface ClientTransport extends RpcPeer.Outbound, AutoCloseable {

    /** 传输交回来的东西。 */
    interface Inbound {

        /** 对方发来一条消息。 */
        void message(RpcMessage message);

        /** 这个请求的答复不会来了:没送到,或它的流断了、接不上。 */
        void lost(JsonPrimitive requestId, IOException why);
    }

    /**
     * 开始一个会话的收发。再调一次是从头开一个新会话(Streamable HTTP 的会话被服务端结束、答 404 之后,规范要求重新握手)。
     */
    void open(Inbound inbound) throws IOException;

    /**
     * 发一条消息。请求交出去就返回,它的答复经 {@link Inbound#message} 回来,送不到经 {@link Inbound#lost};通知与答复送到才返回。
     *
     * @throws SessionExpired Streamable HTTP 的会话已被服务端结束
     */
    @Override
    void send(RpcMessage message) throws IOException;

    /** 握手做完、版本谈定:Streamable HTTP 此后每个请求带版本头,并开 GET 流听服务端与请求无关的消息(返回时流已开好或已被拒)。 */
    void initialized(ProtocolVersion version) throws IOException;

    /** 关掉:告诉服务端结束会话。关了就是关了。 */
    @Override
    void close();
}
