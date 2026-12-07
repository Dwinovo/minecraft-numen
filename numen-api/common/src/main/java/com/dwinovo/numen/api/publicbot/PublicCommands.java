package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

/**
 * {@code /zbot}:全服所有人对着同一位公共 AI 用的那几条命令。
 *
 * <p>{@code status} 谁都能看;{@code setup} / {@code stop} / {@code ask} / {@code remove} 要管理员。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicCommands {

    private PublicCommands() {
    }

    /** 挂进命令树。公共模式没开时,这些命令只会回一句"本服没有公共 AI"。 */
    public static void graft(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("zbot")
                .then(Commands.literal("status").executes(PublicCommands::status))
                .then(Commands.literal("setup").requires(PublicCommands::admin).executes(PublicCommands::setup))
                .then(Commands.literal("stop").requires(PublicCommands::admin).executes(PublicCommands::stop))
                .then(Commands.literal("remove").requires(PublicCommands::admin).executes(PublicCommands::remove))
                .then(Commands.literal("ask").requires(PublicCommands::admin)
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> ask(ctx, StringArgumentType.getString(ctx, "text")))));
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher, root);
    }

    private static boolean admin(CommandSourceStack source) {
        return Services.permissions().isGameMaster(source);
    }

    private static boolean enabled(MinecraftServer server) {
        return com.dwinovo.numen.api.brain.ModelServices.of(server).settings().publicMode();
    }

    private static int status(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        if (!enabled(server)) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_OFF), false);
            return 1;
        }
        Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE), false);
            return 1;
        }
        NumenPlayer body = PublicBot.body(server);
        String name = e.getValue().name();
        if (body == null) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_AWAY, name), false);
            return 1;
        }
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_HERE, name,
                PublicStatus.describe(server)), false);
        return 1;
    }

    private static int setup(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        if (!enabled(server)) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_OFF));
            return 0;
        }
        ServerPlayer player = src.getPlayer();
        ServerLevel level = player != null ? player.level() : server.overworld();
        Vec3 at = player != null ? player.position() : Vec3.atBottomCenterOf(level.getRespawnData().pos());
        PublicControl.setup(server, level, at, msg -> src.sendSuccess(() -> msg, true));
        return 1;
    }

    private static int stop(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!PublicControl.stop(src.getServer())) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_STOPPED), true);
        return 1;
    }

    private static int remove(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        NumenPlayer body = PublicBot.body(server);
        if (body == null) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE));
            return 0;
        }
        Companions.dismiss(server, body);
        PublicPanel.refreshAll(server);
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_REMOVED), true);
        return 1;
    }

    private static int ask(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String text) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        boolean ok = PublicChat.deliver(src.getServer(), player, src.getTextName(), text, true);
        if (!ok) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ABSENT));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ASKED), false);
        return 1;
    }
}
