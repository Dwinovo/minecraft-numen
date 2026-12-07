package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.UUID;

/**
 * 公共 AI 的身体与登记:她记在虚拟主人({@link PublicOwner})名下,全服只有一位。
 *
 * <p>对外只有两件事要问它:她现在在不在世界里({@link #body}),以及她那一条登记({@link #entry})——名册、面板、
 * 状态快照都按登记里的 id 找她。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicBot {

    private PublicBot() {
    }

    /** 虚拟主人名下的那一条登记(只取第一条)。 */
    public static Map.Entry<UUID, CompanionRegistry.Entry> entry(MinecraftServer server) {
        for (Map.Entry<UUID, CompanionRegistry.Entry> e : CompanionRegistry.get(server).ownedBy(PublicOwner.UUID)) {
            return e;
        }
        return null;
    }

    /** 她的身体;不在世界里(没建过、被收回、还没醒来)时为 {@code null}。 */
    public static NumenPlayer body(MinecraftServer server) {
        Map.Entry<UUID, CompanionRegistry.Entry> e = entry(server);
        return e == null ? null : NumenPlayer.findByUuid(server, e.getKey());
    }

    /** 这具身体是不是公共 AI 的。 */
    public static boolean is(NumenPlayer body) {
        return body != null && PublicOwner.is(body.getOwnerUuid());
    }
}
