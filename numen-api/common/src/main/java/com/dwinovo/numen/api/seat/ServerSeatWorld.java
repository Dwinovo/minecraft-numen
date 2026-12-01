package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.owner.Presence;
import com.dwinovo.numen.api.agent.request.TaskReport;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.program.ClientTransport;
import com.dwinovo.numen.api.program.LocalPrograms;
import com.dwinovo.numen.api.program.ProgramRunner;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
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
     * 她直接说出口的话,原版聊天的样子({@code chat.type.text},原版"&lt;名字&gt; 话"那一行的语言键,谁的客户端都认得),只发给她的主人、
     * 他在游戏里才发。服务端唯一替她说话的一处,客户端从不碰聊天。
     */
    @Override
    public void say(UUID companion, String text) {
        MinecraftServer server = running();
        CompanionRegistry.Entry entry = CompanionRegistry.get(server).find(companion);
        ServerPlayer owner = entry == null ? null : server.getPlayerList().getPlayer(entry.owner());
        if (owner != null) {
            owner.sendSystemMessage(Component.translatable("chat.type.text", entry.name(), text));
        }
    }

    @Override
    public JsonObject catalog(UUID companion) {
        return SeatCatalog.of(companion);
    }

    /**
     * 名册里每只同伴与她的主人;同伴的名字取名册上的,人的名字只取 {@code people}(从"见过的人"那本账读来的,见 {@code PeopleBook}):
     * 人的名字没有第二个出处。账里没有的人,显示时只有身份。
     */
    @Override
    public com.dwinovo.numen.api.contact.Roster roster(java.util.Map<UUID, String> people) {
        CompanionRegistry registry = CompanionRegistry.get(running());
        java.util.Map<UUID, UUID> owners = new java.util.HashMap<>();
        java.util.Map<UUID, String> names = new java.util.HashMap<>(people);
        for (UUID uuid : registry.all()) {
            CompanionRegistry.Entry entry = registry.find(uuid);
            owners.put(uuid, entry.owner());
            names.put(uuid, entry.name());
        }
        return new com.dwinovo.numen.api.contact.Roster(owners, names);
    }

    @Override
    public com.dwinovo.numen.api.db.Database database() {
        return com.dwinovo.numen.api.database.WorldDatabase.of(running());
    }
}
