package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.social.MessageRef;

import java.util.UUID;

/**
 * 发一条消息的事务里,给被叫醒的同伴的队列放一条指针:由持有队列与座位的一方({@code seat})实现,联系人这一层只说"给她放这一条"。
 * 放进去的和消息在同一个事务里,所以消息与指针要么都在、要么都不在。
 */
@FunctionalInterface
public interface Mail {

    /** 在 {@code tx} 里给 {@code companion} 的队列放一条指着 {@code message} 的条目。 */
    void point(Tx tx, UUID companion, MessageRef message);
}
