package com.dwinovo.numen.api.database;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Notice;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.api.records.RosterBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.api.social.Directory;
import com.dwinovo.numen.permission.PermissionBook;
import net.minecraft.server.MinecraftServer;

import java.util.Collection;
import java.util.UUID;

/**
 * 遣散她在数据库里意味着什么:一个事务里,她在每一本账里的一切都没了。哪些账里有她只由 {@link #companion} 这一张清单说了算——
 * 往库里加一本记着同伴的账,在这里加一行。
 */
public final class Forgetting {

    private Forgetting() {}

    /**
     * 她在库里的一切:她在名册上的那一行、她的记录、记忆、队列、定时、主人给她定的设置,与她的联系人和群。在调用方开的事务里做,所以要么都没了要么都在;
     * 看得到她的聊天的人事务提交之后收到通知({@code notices}),所以 {@code directory} 须是遣散之前的名册快照。
     */
    public static void companion(Tx tx, Directory directory, Notice.Sink notices, UUID companion) {
        String who = companion.toString();
        RosterBook.remove(tx, who);
        StreamBook.forget(tx, who);
        MemoryBook.forget(tx, who);
        QueueBook.forget(tx, who);
        TimerBook.forget(tx, who);
        PermissionBook.forgetCompanion(tx, who);
        Contacts.forgetCompanion(tx, directory, notices, who);
    }

    /** 这几只同伴在库里的一切一起没了(一个事务)。失败记错误日志;没有谁在原地等着。 */
    public static void companions(MinecraftServer server, Directory directory, Notice.Sink notices, Collection<UUID> companions) {
        WorldDatabase.of(server).write(tx -> {
            companions.forEach(companion -> companion(tx, directory, notices, companion));
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                Constants.LOG.error("[numen-db] cannot forget the dismissed companion(s) {}; their rows stay in the database",
                        companions, failed);
            }
        });
    }
}
