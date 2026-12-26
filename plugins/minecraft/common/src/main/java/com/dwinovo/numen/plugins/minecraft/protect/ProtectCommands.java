package com.dwinovo.numen.plugins.minecraft.protect;

import java.util.List;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import static com.dwinovo.numen.plugins.minecraft.protect.HomeProtection.KEY;

/** 以玩家当前位置或床为中心的持久保护区。只有房主或管理员管理。 */
final class ProtectCommands {
    private ProtectCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> verb() {
        return Commands.literal("protect")
                .requires(source -> source.getEntity() instanceof ServerPlayer && !(source.getEntity() instanceof NumenPlayer)
                        && Services.permissions().isAdmin(source))
                .executes(ProtectCommands::list)
                .then(create("here", false, false))
                .then(create("strict", false, true))
                .then(create("home", true, false))
                .then(Commands.literal("list").executes(ProtectCommands::list))
                .then(Commands.literal("remove")
                        .executes(ctx -> remove(ctx, false)))
                .then(Commands.literal("clear")
                        .executes(ctx -> remove(ctx, true)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> create(String name, boolean bed, boolean strict) {
        return Commands.literal(name)
                .executes(ctx -> add(ctx, 32, bed, strict))
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, ProtectedZone.MAX_RADIUS))
                        .executes(ctx -> add(ctx, IntegerArgumentType.getInteger(ctx, "radius"), bed, strict)));
    }

    private static int add(CommandContext<CommandSourceStack> ctx, int radius, boolean bed, boolean strict)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BlockPos center = bed ? player.getRespawnPosition() : player.blockPosition();
        if (center == null) {
            ctx.getSource().sendFailure(Component.translatable(KEY + "no_bed"));
            return 0;
        }
        ProtectedZone.Box area = ProtectedZone.Box.around(bed ? player.getRespawnDimension() : player.level().dimension(),
                center, radius, strict, player.getName().getString());
        try {
            if (ProtectedZoneRegistry.get(ctx.getSource().getServer()).add(area) == null) {
                ctx.getSource().sendFailure(Component.translatable(KEY + "full", ProtectedZone.MAX_ZONES));
                return 0;
            }
        } catch (IllegalStateException ex) {
            return unavailable(ctx, ex);
        }
        ctx.getSource().sendSuccess(() -> saved(radius, area), false);
        return 1;
    }

    private static Component describe(ProtectedZone.Box box) {
        return Component.translatable(KEY + "box", box.label(), box.dimension().location().toString(),
                Component.translatable(KEY + (box.strict() ? "strict" : "normal")),
                new BlockPos(box.minX(), box.minY(), box.minZ()).toShortString(),
                new BlockPos(box.maxX(), box.maxY(), box.maxZ()).toShortString());
    }

    static Component saved(int radius, ProtectedZone.Box box) {
        return Component.translatable(KEY + "saved", radius, describe(box));
    }

    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        final List<ProtectedZone.Box> areas;
        try {
            areas = ProtectedZoneRegistry.get(ctx.getSource().getServer()).all();
        } catch (IllegalStateException ex) {
            return unavailable(ctx, ex);
        }
        if (areas.isEmpty()) ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "empty"), false);
        for (var area : areas) ctx.getSource().sendSuccess(() -> describe(area), false);
        return areas.size();
    }

    private static int remove(CommandContext<CommandSourceStack> ctx, boolean all) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        int removed;
        try {
            var registry = ProtectedZoneRegistry.get(ctx.getSource().getServer());
            removed = all ? registry.clear() : registry.removeAt(player.level().dimension(), player.blockPosition());
        } catch (IllegalStateException ex) {
            return unavailable(ctx, ex);
        }
        if (removed == 0 && !all) ctx.getSource().sendFailure(Component.translatable(KEY + "outside"));
        else ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "removed", removed), false);
        return removed;
    }

    private static int unavailable(CommandContext<CommandSourceStack> ctx, IllegalStateException ex) {
        Constants.LOG.error("[numen-protect] Protected areas are unavailable and locked read-only: {}", ex.getMessage());
        ctx.getSource().sendFailure(Component.translatable(KEY + "unavailable"));
        return 0;
    }
}
