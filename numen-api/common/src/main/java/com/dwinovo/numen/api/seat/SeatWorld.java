package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.program.ProgramRunner;
import com.google.gson.JsonObject;

import com.dwinovo.numen.api.talk.Spoken;

import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * 座位要用到的服务端的世界:谁创建了她、她此刻的样子、程序交给谁跑、她的话怎么说出口、她能做什么。座位自己不碰 Minecraft,
 * 产品里是 {@code ServerSeatWorld},单测与没有服务器的进程里是各自的实现。
 *
 * <p>线程:除 {@link #main}、{@link #catalog} 外都只在 {@link #main} 上调。
 */
public interface SeatWorld {

    /** 服务端主线程。 */
    Executor main();

    /** 这位玩家是不是这只同伴的创建者,并且装着可用的客户端:只有这样的连接坐得上她的座位。 */
    boolean mayOpen(UUID player, UUID companion);

    /** 她此刻的样子,读身体写成;只在 {@link #main} 上调。 */
    SeatState state(UUID companion);

    /** 主世界的游戏刻。 */
    long gameTime();

    /** 主世界的时刻({@code dayTime}),事件盖时间戳用。 */
    long dayTime();

    /** 程序、叫停与切断交给谁:身体所在的这一端。 */
    ProgramRunner programs();

    /**
     * 她的座位上有没有人坐变了(客户端坐上、断线、被顶替):世界据此让她的身体回来或登出。在 {@link #main} 上调。
     */
    default void occupancyChanged(UUID companion) {
    }

    /** {@code person} 是不是她的主人。 */
    boolean owns(UUID companion, UUID person);

    /** 她的话在聊天里说出来:{@code spoken} 说的是她在答谁、在哪儿说的,话回到那里。 */
    void say(UUID companion, String text, Spoken spoken);

    /** 她能做什么:注册表里服务端拥有的那些,含 {@code version}。任何线程。 */
    JsonObject catalog(UUID companion);

    /** 这个世界的定时:她的提醒与主人给她定的日程。任何线程。 */
    com.dwinovo.numen.api.task.Timers timers();

    /**
     * 此刻的名册快照:每只同伴的主人、玩家与同伴的名字,再加 {@code people} 里每个人的名字(不在线的取服务器记着的最后一个名字,
     * 服务器真不知道才没有)。联系人的事务在数据库的车道上跑,不碰名册,只用这一份。只在 {@link #main} 上调。
     */
    com.dwinovo.numen.api.contact.Roster roster(java.util.Collection<UUID> people);

    /**
     * 这个服务器按这个名字认识的玩家(不含同伴):在线的,与服务器记着名字的(档案缓存);不去网上查,不会因为网络而等。
     * 只在 {@link #main} 上调。
     */
    java.util.List<UUID> playersNamed(String name);

    /** 这个世界的数据库(她的对话记录在里面)。任何线程。 */
    com.dwinovo.numen.api.db.Database database();

    /**
     * 会话印为 {@code tag} 的群里,{@code viewer} 用得了的成员(按成员表的顺序);没有这个群是空表。只在 {@link #main} 上调。
     */
    java.util.List<UUID> membersOf(UUID viewer, String tag);
}
