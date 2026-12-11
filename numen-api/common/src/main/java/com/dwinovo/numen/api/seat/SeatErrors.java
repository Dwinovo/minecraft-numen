package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.mcp.rpc.RpcException;

/** 座位上请求被拒时的 JSON-RPC 错误:码取自规范留给应用的 -32000 段,说明写给调试的人,英文。 */
final class SeatErrors {

    /** 这只同伴不存在,或不是这条连接的玩家创建的。 */
    static final int NOT_YOURS = -32001;
    /** 这条连接没有坐着她的座位:先 {@link SeatMethods#SEAT_OPEN}。 */
    static final int NO_SEAT = -32002;
    /** 她的身体换过一次了:脑子以为的代数对不上。 */
    static final int STALE_GENERATION = -32003;

    /** 联系人那一层拒绝了这件事:错误的 message 是原因代码(social 的 Reason 的名字),不是一句话,显示的文字由客户端按代码去说。 */
    static final int REFUSED = -32004;

    /** {@link SeatMethods#SEAT_LOST} 的原因:被别的连接顶替。 */
    static final String DISPLACED = "displaced";
    /** {@link SeatMethods#SEAT_LOST} 的原因:这条连接的追加没能落进数据库。 */
    static final String WRITE_FAILED = "write_failed";

    private SeatErrors() {}

    static RpcException notYours(java.util.UUID companion) {
        return new RpcException(NOT_YOURS, "companion " + companion + " does not exist or was not created by you; "
                + "only her creator's connection may open her seat");
    }

    static RpcException noSeat(java.util.UUID companion) {
        return new RpcException(NO_SEAT, "the seat of companion " + companion + " is not open on this connection; "
                + "send " + SeatMethods.SEAT_OPEN + " first");
    }

    static RpcException refused(com.dwinovo.numen.api.social.Reason reason) {
        return new RpcException(REFUSED, reason.name());
    }

    static RpcException staleGeneration(long believed, long actual) {
        return new RpcException(STALE_GENERATION, "her body is at generation " + actual + ", not " + believed
                + ": she entered the world again since you last heard from her, so this is not the body you meant");
    }
}
