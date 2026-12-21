package com.dwinovo.numen.api.entity;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;

import net.minecraft.commands.CommandSource;
import com.dwinovo.numen.api.config.Authority;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.ValidationWrapper;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@code /numen} 这棵树的形状与观众:玩家的指令(令牌、设置、drive……)每条都解析到有执行体的节点、参数取得到,
 * 写错的解析不通;整个根只给不是她的来源,她一条都解析不通。执行、真服务器发给玩家的指令树,在 GameTest 里钉。
 */
@Tag("mc")
class NumenCommandsTest {

    private static boolean booted;
    private CommandDispatcher<CommandSourceStack> dispatcher;
    /** 控制台那样的来源:不是她。 */
    private CommandSourceStack console;
    /** 她:权限集里带着同伴的标记({@link NumenPlayer#permissions} 给的就是这样一份)。 */
    private CommandSourceStack her;

    @BeforeAll
    static void boot() {
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
    }

    @BeforeEach
    void setUp() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过命令树钉桩");
        dispatcher = new CommandDispatcher<>();
        NumenCommands.register(dispatcher);
        console = source(OWNER);
        her = source(HERS);
    }

    private static final PermissionSet OWNER = LevelBasedPermissionSet.OWNER;
    private static final PermissionSet HERS = OWNER.union(permission -> permission.equals(Authority.COMPANION));

    private static CommandSourceStack source(PermissionSet permissions) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, permissions,
                Component.literal("test"), null);
    }

    /** 整行解析到底、落在有执行体的节点上,返回参数表。 */
    private Map<String, ParsedArgument<CommandSourceStack, ?>> runs(String command, CommandSourceStack source) {
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(command, source);
        assertFalse(parsed.getReader().canRead(), "not fully parsed: " + command + " " + parsed.getExceptions());
        CommandContextBuilder<CommandSourceStack> context = parsed.getContext();
        while (context.getChild() != null) {
            context = context.getChild();
        }
        assertNotNull(context.getCommand(), "no command at the end of: " + command);
        return context.getArguments();
    }

    private Map<String, ParsedArgument<CommandSourceStack, ?>> runs(String command) {
        return runs(command, console);
    }

    private boolean fails(String command, CommandSourceStack source) {
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(command, source);
        CommandContextBuilder<CommandSourceStack> context = parsed.getContext();
        return parsed.getReader().canRead() || !parsed.getExceptions().isEmpty() || context.getCommand() == null;
    }

    private boolean fails(String command) {
        return fails(command, console);
    }

    @Test
    void aTokenTakesARoleThenWhichCompanionsThenHowManyDays() {
        runs("numen token create brain");
        runs("numen token create channel all");
        assertEquals(30, runs("numen token create brain all 30").get("days").getResult());
        assertEquals("Aria", runs("numen token create brain Aria").get("companion").getResult());
        assertEquals("小 爱", runs("numen token create channel \"小 爱\" 7").get("companion").getResult());
        runs("numen token list");
        assertEquals("a1b2c3", runs("numen token revoke a1b2c3").get("id").getResult());
        assertTrue(fails("numen token create"), "a role is required");
        assertTrue(fails("numen token create owner"), "only the roles a token can have");
        assertTrue(fails("numen token create brain all 0"), "a token lasts at least a day");
        assertTrue(fails("numen token revoke"), "an id is required");
    }

    @Test
    void driveTakesACompanionAndTheRestOfTheLineAsAProgram() {
        assertEquals("plugin.command.run(\"give @s minecraft:diamond 2\")",
                runs("numen drive Aria plugin.command.run(\"give @s minecraft:diamond 2\")").get("program").getResult());
        assertTrue(fails("numen drive Aria"), "a program is required");
        assertTrue(fails("numen drive Aria numen.tasks()", source(LevelBasedPermissionSet.ALL)), "drive is for ops");
    }

    /** 这棵树只给玩家:她开不了设置、发不了令牌、drive 不了别人。 */
    @Test
    void thePlayersVerbsAreNotHers() {
        for (String line : new String[]{"numen settings", "numen debug", "numen token list",
                "numen drive Aria numen.tasks()"}) {
            runs(line, console);
            assertTrue(fails(line, her), "she can reach " + line);
        }
        assertTrue(!dispatcher.getRoot().getChild(NumenCommands.ROOT).canUse(her), "she can use the /numen root");
        assertTrue(!dispatcher.getSmartUsage(dispatcher.getRoot(), her).containsKey(
                dispatcher.getRoot().getChild(NumenCommands.ROOT)), "her usage lists /numen");
    }

    /** 原版建出来的指令树是快照:一格插件指令在下一次建树时进树、撤回的在下一次建树时出树;撞名的在登记那一刻就抛。 */
    @Test
    void aPluggedVerbIsInTheTreeBuiltAfterItsPluggedAndGoneInTheOneBuiltAfterItIsWithdrawn() {
        var handle = NumenCommands.plug(net.minecraft.commands.Commands.literal("gt_live").executes(ctx -> 1));
        Commands whilePlugged = build();
        assertTrue(parses(whilePlugged, "numen gt_live", OWNER));
        assertTrue(!parses(whilePlugged, "numen gt_live", HERS), "the root is still the players' only");
        assertThrows(IllegalStateException.class,
                () -> NumenCommands.plug(net.minecraft.commands.Commands.literal("gt_live")));
        assertThrows(IllegalStateException.class,
                () -> NumenCommands.plug(net.minecraft.commands.Commands.literal("settings")));

        handle.close();
        assertTrue(parses(whilePlugged, "numen gt_live", OWNER), "a built tree is a snapshot");
        Commands afterWithdrawn = build();
        assertTrue(!parses(afterWithdrawn, "numen gt_live", OWNER));
        assertTrue(parses(afterWithdrawn, "numen settings", OWNER));
    }

    /** 像服务器启动与 {@code /reload} 那样建一棵指令树(原版在构造里把它转成解析与补全两份快照)。 */
    private static Commands build() {
        return new Commands(NumenCommands::register);
    }

    /** 这一行在这棵树的快照上、以这份权限能不能读通并落在可执行的一格上。 */
    private static boolean parses(Commands commands, String line, PermissionSet permissions) {
        ParseContext context = new ParseContext.Simple(permissions, VanillaRegistries.createWorldLookup(),
                FeatureFlags.REGISTRY.allFlags(), ValidationWrapper.Provider.LAZY);
        try {
            commands.parseBox().parse(line, context).unpack();
            return true;
        } catch (CommandSyntaxException e) {
            return false;
        }
    }

    /** 同名的一格挂两次:Brigadier 会悄悄并成一格,留下先来那一格的观众,所以当场抛出。 */
    @Test
    void aNameUnderNumenIsGraftedOnce() {
        assertThrows(IllegalStateException.class, () -> NumenCommands.graft(dispatcher,
                net.minecraft.commands.Commands.literal("settings")));
    }
}
