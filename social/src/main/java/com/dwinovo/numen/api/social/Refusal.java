package com.dwinovo.numen.api.social;

/**
 * 一个操作不被允许:带着原因代码。本模块里所有"不行"都是它,没有第二种。在事务里抛出,事务整个回滚——这是有意的:
 * 一次操作要么全做完,要么什么都没发生。消息只写给调试的人看,英文。
 */
public final class Refusal extends RuntimeException {

    private final Reason reason;

    public Refusal(Reason reason, String detail) {
        super(reason + ": " + detail);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
