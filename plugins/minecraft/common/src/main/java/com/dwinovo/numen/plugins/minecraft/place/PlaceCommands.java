package com.dwinovo.numen.plugins.minecraft.place;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /numen place 使用与同伴相同的地点簿。 */
public final class PlaceCommands {

    private static final String KEY = "numen_minecraft.place.";

    private PlaceCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> verb() {
        return Commands.literal("place")
                .requires(source -> source.getEntity() instanceof ServerPlayer && !(source.getEntity() instanceof NumenPlayer))
                .executes(PlaceCommands::list)
                .then(Commands.literal("list").executes(PlaceCommands::list))
                .then(Commands.literal("here")
                        .then(Commands.argument("description", StringArgumentType.greedyString())
                                .executes(ctx -> save(ctx, null))))
                .then(Commands.literal("at")
                        .then(Commands.argument("x", IntegerArgumentType.integer(-30_000_000, 29_999_999))
                                .then(Commands.argument("y", IntegerArgumentType.integer(-2048, 2047))
                                        .then(Commands.argument("z", IntegerArgumentType.integer(-30_000_000, 29_999_999))
                                                .then(Commands.argument("description", StringArgumentType.greedyString())
                                                        .executes(ctx -> save(ctx, new BlockPos(
                                                                IntegerArgumentType.getInteger(ctx, "x"),
                                                                IntegerArgumentType.getInteger(ctx, "y"),
                                                                IntegerArgumentType.getInteger(ctx, "z")))))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.greedyString()).executes(PlaceCommands::remove)))
                .then(Commands.literal("clear")
                        .executes(PlaceCommands::clear));
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        try {
            var places = book(ctx).all();
            if (places.isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "empty"), false);
            }
            for (PlaceBook.Place place : places) {
                ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "entry", place.line()), false);
            }
            return places.size();
        } catch (IllegalStateException e) {
            return unavailable(ctx, e);
        }
    }

    record Description(String name, String tags) {}

    /** Brigadier 的非引号 string 只收 ASCII。整段读取才能直接输入中文名,带空格的名字仍可用引号。 */
    static Description parse(String text) {
        String value = text.strip();
        if (value.isEmpty()) return new Description("", "");
        char close = switch (value.charAt(0)) {
            case '"', '\'' -> value.charAt(0);
            case '“' -> '”';
            case '「' -> '」';
            case '『' -> '』';
            default -> 0;
        };
        int end = 0;
        if (close != 0) {
            end = value.indexOf(close, 1) + 1;
            if (end == 0) return new Description("", "");
        } else {
            while (end < value.length() && !Character.isWhitespace(value.charAt(end))) end++;
        }
        return new Description(PlaceBook.cleanName(value.substring(0, end)),
                PlaceBook.cleanName(value.substring(end)));
    }

    private static int save(CommandContext<CommandSourceStack> ctx, BlockPos at) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Description input = parse(StringArgumentType.getString(ctx, "description"));
        if (PlaceBook.normalize(input.name()).isEmpty() || input.name().length() > PlaceBook.MAX_NAME_CHARS) {
            ctx.getSource().sendFailure(Component.translatable(KEY + "name", PlaceBook.MAX_NAME_CHARS));
            return 0;
        }
        BlockPos pos = at == null ? PlaceBook.aimPosition(player, player.level()) : at;
        try {
            PlaceBook.Place place = book(ctx).remember(input.name(), PlaceBook.splitTags(input.tags()),
                    player.level().dimension(), pos, PlaceBook.blockIdAt(player.level(), pos), "");
            if (place == null) {
                ctx.getSource().sendFailure(Component.translatable(KEY + "full", PlaceBook.MAX_PLACES));
                return 0;
            }
            ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "saved", place.line()), false);
            return 1;
        } catch (IllegalStateException e) {
            return unavailable(ctx, e);
        }
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        String name = PlaceBook.cleanName(StringArgumentType.getString(ctx, "name"));
        try {
            if (!book(ctx).forget(name, ctx.getSource().getLevel().dimension())) {
                ctx.getSource().sendFailure(Component.translatable(KEY + "missing", name));
                return 0;
            }
            ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "removed", name), false);
            return 1;
        } catch (IllegalStateException e) {
            return unavailable(ctx, e);
        }
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        try {
            int n = book(ctx).clear();
            ctx.getSource().sendSuccess(() -> Component.translatable(KEY + "cleared", n), false);
            return n;
        } catch (IllegalStateException e) {
            return unavailable(ctx, e);
        }
    }

    private static int unavailable(CommandContext<CommandSourceStack> ctx, IllegalStateException error) {
        Constants.LOG.error("[numen-place] Place book is unavailable and locked read-only: {}", error.getMessage());
        ctx.getSource().sendFailure(Component.translatable(KEY + "unavailable"));
        return 0;
    }

    private static PlaceBook book(CommandContext<CommandSourceStack> ctx) {
        return PlaceBook.get(ctx.getSource().getServer(), ctx.getSource().getEntity().getUUID());
    }
}
