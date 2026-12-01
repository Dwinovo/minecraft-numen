package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.owner.Presence;
import com.dwinovo.numen.api.agent.request.TaskReport;
import com.dwinovo.numen.api.talk.Conversations;
import com.dwinovo.numen.api.talk.Hearing;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.talk.Spoken;
import com.dwinovo.numen.api.talk.Voice;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.program.ClientTransport;
import com.dwinovo.numen.api.program.LocalPrograms;
import com.dwinovo.numen.api.program.ProgramRunner;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.Executor;

/** 产品里的 {@link SeatWorld}:正在跑的那个 Minecraft 服务端。服务器起来时接上,停了放掉。 */
final class ServerSeatWorld implements SeatWorld {

    private volatile MinecraftServer server;
    private volatile LocalPrograms programs;
    private volatile BodyReports reports;

    void start(MinecraftServer server, ClientTransport transport) {
        this.programs = new LocalPrograms(server, transport);
        this.reports = new BodyReports(server);
        this.server = server;
    }

    void stop() {
        this.server = null;
        this.programs = null;
        this.reports = null;
    }

    private MinecraftServer running() {
        MinecraftServer running = server;
        if (running == null) {
            throw new IllegalStateException("no server is running");
        }
        return running;
    }

    @Override
    public Executor main() {
        return task -> running().execute(task);
    }

    @Override
    public boolean mayOpen(UUID player, UUID companion) {
        CompanionRegistry.Entry entry = CompanionRegistry.get(running()).find(companion);
        return entry != null && entry.owner().equals(player) && Presence.hasClient(player);
    }

    @Override
    public com.dwinovo.numen.api.task.Timers timers() {
        return com.dwinovo.numen.api.task.Timers.of(running());
    }

    @Override
    public SeatState state(UUID companion) {
        return reports.state(companion);
    }

    /** 任务槽说她在做什么。 */
    void task(UUID companion, TaskReport report) {
        BodyReports mine = reports;
        if (mine != null) {
            mine.task(companion, report);
        }
    }

    /** 她被遣散了。 */
    void forget(UUID companion) {
        BodyReports mine = reports;
        if (mine != null) {
            mine.forget(companion);
        }
    }

    @Override
    public void occupancyChanged(UUID companion) {
        CompanionRegistry.Entry entry = CompanionRegistry.get(running()).find(companion);
        if (entry != null) {
            Companions.reconcile(running(), entry.owner());
        }
    }

    @Override
    public long gameTime() {
        return running().overworld().getGameTime();
    }

    @Override
    public long dayTime() {
        return running().overworld().getDayTime();
    }

    @Override
    public ProgramRunner programs() {
        return programs;
    }

    @Override
    public boolean owns(UUID companion, UUID person) {
        return Companions.owns(running(), person, companion);
    }

    /**
     * 她的话说出口:{@code spoken} 是她在答谁、他在哪儿问的,话回到那里——面板里问的是他自己的聊天行,私聊回私信,群里回带会话名的聊天行、
     * 同会话的其他成员旁听到一份。服务端唯一说话的一处,客户端从不碰聊天。
     */
    @Override
    public void say(UUID companion, String text, Spoken spoken) {
        MinecraftServer server = running();
        CompanionRegistry.Entry entry = CompanionRegistry.get(server).find(companion);
        if (entry == null) {
            return;
        }
        ServerPlayer to = server.getPlayerList().getPlayer(spoken.who());
        if (to != null) {
            Conversations rooms = Conversations.of(server, spoken.who());
            String title = spoken.conversation() == null ? null : rooms.titleFor(companion, spoken.conversation());
            to.sendSystemMessage(Voice.line(spoken.venue(), entry.name(), title, text));
        }
        if (spoken.conversation() != null) {
            Conversation conv = Conversations.of(server, spoken.who()).get(spoken.conversation());
            if (conv != null) {
                Hearing.heard(server, spoken.who(), conv, companion, text);
            }
        }
    }

    @Override
    public JsonObject catalog(UUID companion) {
        return SeatCatalog.of(companion);
    }

    /**
     * 名册里每只同伴与她的主人;名字取同伴的名字、此刻在线的玩家的名字、她们主人的名字与 {@code people} 里每个人的名字
     * ({@link com.dwinovo.numen.api.entity.NumenPlayer#playerName}:在线的取档案名,不在线的取服务器档案缓存里的最后一个名字)。
     * 服务器真不知道名字的人,显示时只有身份。
     */
    @Override
    public com.dwinovo.numen.api.contact.Roster roster(java.util.Collection<UUID> people) {
        MinecraftServer running = running();
        CompanionRegistry registry = CompanionRegistry.get(running);
        java.util.Map<UUID, UUID> owners = new java.util.HashMap<>();
        java.util.Map<UUID, String> names = new java.util.HashMap<>();
        for (ServerPlayer player : running.getPlayerList().getPlayers()) {
            names.put(player.getUUID(), player.getGameProfile().getName());
        }
        for (UUID uuid : registry.all()) {
            CompanionRegistry.Entry entry = registry.find(uuid);
            owners.put(uuid, entry.owner());
            names.put(uuid, entry.name());
            String owner = com.dwinovo.numen.api.entity.NumenPlayer.playerName(running, entry.owner());
            if (!owner.isEmpty()) {
                names.putIfAbsent(entry.owner(), owner);
            }
        }
        for (UUID person : people) {
            String name = com.dwinovo.numen.api.entity.NumenPlayer.playerName(running, person);
            if (!name.isEmpty()) {
                names.putIfAbsent(person, name);
            }
        }
        return new com.dwinovo.numen.api.contact.Roster(owners, names);
    }

    /**
     * 在线的玩家与服务器记着名字的玩家(Minecraft 的名字不分大小写);同伴也在线、也有名字,但不是"人",不算。
     * 档案缓存({@code GameProfileCache})按名字查({@code get(String)})没找到会去 Mojang 的服务器问,所以不用它:
     * 来过这个世界的玩家在玩家数据目录里都有一份 {@code <UUID>.dat},按 UUID 查缓存({@code get(UUID)})只读本地。
     */
    @Override
    public java.util.List<UUID> playersNamed(String name) {
        MinecraftServer server = running();
        java.util.Set<UUID> found = new java.util.LinkedHashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.getGameProfile().getName().equalsIgnoreCase(name)) {
                found.add(player.getUUID());
            }
        }
        java.nio.file.Path data = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR);
        if (server.getProfileCache() != null && java.nio.file.Files.isDirectory(data)) {
            try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(data)) {
                files.map(file -> file.getFileName().toString())
                        .filter(file -> file.matches("[0-9a-fA-F-]{36}[.]dat"))
                        .map(file -> UUID.fromString(file.substring(0, 36)))
                        .forEach(player -> server.getProfileCache().get(player)
                                .filter(profile -> name.equalsIgnoreCase(profile.getName()))
                                .ifPresent(profile -> found.add(player)));
            } catch (java.io.IOException unreadable) {
                throw new java.io.UncheckedIOException("cannot list the player data of the world", unreadable);
            }
        }
        CompanionRegistry registry = CompanionRegistry.get(server);
        found.removeIf(id -> registry.find(id) != null);
        return java.util.List.copyOf(found);
    }

    @Override
    public com.dwinovo.numen.api.db.Database database() {
        return com.dwinovo.numen.api.database.WorldDatabase.of(running());
    }

    @Override
    public java.util.List<UUID> membersOf(UUID viewer, String tag) {
        Conversation conv = Conversations.of(running(), viewer).get(tag);
        if (conv == null) {
            return java.util.List.of();
        }
        CompanionRegistry registry = CompanionRegistry.get(running());
        return conv.members().stream().filter(member -> {
            CompanionRegistry.Entry entry = registry.find(member);
            return entry != null && entry.owner().equals(viewer);
        }).toList();
    }
}
