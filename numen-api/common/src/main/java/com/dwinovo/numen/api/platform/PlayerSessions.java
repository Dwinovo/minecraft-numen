package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.owner.OwnerPresence;
import com.dwinovo.numen.api.records.PeopleBook;
import com.dwinovo.numen.api.owner.Presence;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.ServerHelloPayload;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家登入、登出、换维度时 Numen API 要做的事——每个平台把自己的事件接到这三个入口,不各抄一份。
 * 同伴自己也是 {@link ServerPlayer},她登入登出走的是别的路(见 {@code Companions}),这里一律跳过。
 *
 * <p>线程:服务端主线程。
 */
public final class PlayerSessions {

    /** 已经开过场(发过 {@link ServerHelloPayload})的玩家。 */
    private static final Set<UUID> ANNOUNCED = ConcurrentHashMap.newKeySet();

    static {
        ServerLifecycle.onStopped(ANNOUNCED::clear);
    }

    private PlayerSessions() {}

    /**
     * 拒绝一条连接时说的话:这台服务器装的是哪一版 Numen,客户端要装同一版。两种情况说的是同一句——配置阶段客户端拿不出凭据
     * ({@code INetworkChannel#requireOnClient}),进来之后它报的协议版本对不上({@code Replies#reported})。
     * 带着语言键,有这个键的客户端照自己的语言翻;没有的(没装 Numen,或装的那一版里还没有它)显示服务端语言表里的这一句。任何线程。
     */
    public static Component clientRequired() {
        return Component.translatableWithFallback(Keys.CLIENT_REQUIRED,
                Language.getInstance().getOrDefault(Keys.CLIENT_REQUIRED),
                Services.platform().modVersion(Constants.MOD_ID));
    }

    /** 一位玩家登入了:他用得了的同伴排队等着对账(该回来的回来),对他的客户端开场。 */
    public static void joined(ServerPlayer player) {
        if (player instanceof NumenPlayer) {
            return;
        }
        // 只排队,不在这儿对账:登入事件跑在原版 placeNewPlayer 内部,在这里出的任何异常都会打断主人的入场,
        // 客户端只看到"无效的玩家数据"。
        Companions.scheduleReconcile(player.getUUID());
        // 他的名字记进"见过的人":界面、通知与按名字找人都从那里取;没有谁在服务器线程上同步地读它,所以没有内存里的副本
        String person = player.getUUID().toString();
        String name = player.getGameProfile().getName();
        long now = System.currentTimeMillis();
        WorldDatabase.keep(WorldDatabase.of(player.level().getServer()), "remember the person " + person,
                tx -> PeopleBook.put(tx, person, name, now));
        channelReady(player);
    }

    /**
     * 这位玩家在世界里、他的连接也登记了开场的频道:发 {@link ServerHelloPayload},告诉他的客户端服务端说哪一版协议。
     * 由服务端先开口,是因为客户端自己不知道这两个条件什么时候齐——Fabric 客户端触发进服事件在它登记频道之前。
     * 客户端版本对得上就报到(Hello),名册和别的东西等报到之后才发(见 {@code Replies#hello})。两个条件谁后成立,谁来调——
     * 登入和频道登记各调一次;一次会话里只开一次场(重复调用无害)。
     */
    public static void channelReady(ServerPlayer player) {
        if (player instanceof NumenPlayer || !player.level().getServer().getPlayerList().getPlayers().contains(player)
                || !Services.network().canSend(player, ServerHelloPayload.TYPE)
                || !ANNOUNCED.add(player.getUUID())) {
            return;
        }
        NumenNetwork.sendToPlayer(player, new ServerHelloPayload(Presence.PROTOCOL));
    }

    /**
     * 主人断线:等他的客户端答复的反向请求失败;他用得了的同伴里,表上已无人在场的收掉在跑的程序,都排队等着对账
     * (登出事件跑在原版 {@code PlayerList.remove} 内部,他还在玩家表里,到下一个服务端刻才算得准他在不在场)。
     */
    public static void left(ServerPlayer player) {
        if (!(player instanceof NumenPlayer)) {
            OwnerPresence.playerLeft(player.level().getServer(), player.getUUID());
            Companions.scheduleReconcile(player.getUUID());
            ANNOUNCED.remove(player.getUUID());
        }
    }

    /** 同伴自己穿过了传送门:告诉她的大脑(环境事件)。 */
    public static void changedDimension(ServerPlayer player) {
        if (player instanceof NumenPlayer companion) {
            Companions.onDimensionChanged(companion);
        }
    }
}
