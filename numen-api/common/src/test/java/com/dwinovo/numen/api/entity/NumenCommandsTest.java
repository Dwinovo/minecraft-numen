package com.dwinovo.numen.api.entity;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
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
 * {@code /numen} 这棵树的形状与观众:玩家的管理指令(权限、征询、drive……)每条都解析到有执行体的节点、参数取得到,
 * 写错的解析不通;整个根只给不是她的来源,她一条都解析不通。执行与鉴权(只认主人)、真服务器发给玩家的指令树,在 GameTest
 * 里钉。
 */
@Tag("mc")
class NumenCommandsTest {

    private static boolean booted;
    private CommandDispatcher<CommandSourceStack> dispatcher;
    /** 控制台那样的来源:不是她。 */
    private CommandSourceStack console;
    /** 她:来源实体是一具 {@link NumenPlayer}。 */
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
    void setUp() throws ReflectiveOperationException {
        assumeTrue(booted, "Minecraft 引导不可用,跳过命令树钉桩");
        dispatcher = new CommandDispatcher<>();
        NumenCommands.register(dispatcher);
        console = source(null);
        her = source(body());
    }

    private static CommandSourceStack source(NumenPlayer entity) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER,
                Component.literal("test"), null).withEntity(entity);
    }

    /**
     * 一具不经构造的 {@link NumenPlayer}:它的构造要一台服务器,而这里只让 {@code requires} 看"来源实体是不是她"。
     */
    private static NumenPlayer body() throws ReflectiveOperationException {
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (NumenPlayer) ((sun.misc.Unsafe) field.get(null)).allocateInstance(NumenPlayer.class);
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
    void settingsAreShownSetAndPresetPerCompanion() {
        assertEquals("Aria", runs("numen permission show Aria").get("name").getResult());
        assertEquals("drop", runs("numen permission set Aria drop allow").get("verb").getResult());
        runs("numen permission set Aria use_item deny");
        assertEquals("observe", runs("numen permission preset Aria observe").get("preset").getResult());
        runs("numen permission preset Aria bypass");
        runs("numen permission preset Aria factory");
        assertTrue(fails("numen permission set Aria drop"), "a tier is required");
        assertTrue(fails("numen permission preset Aria"), "a preset is required");
    }

    @Test
    void theNeverAskListTakesAVerbAndAnEntry() {
        assertEquals("minecraft:stone",
                runs("numen permission list add Aria break minecraft:stone").get("entry").getResult());
        runs("numen permission list remove Aria break minecraft:stone");
        assertEquals("setblock", runs("numen permission list add Aria command setblock").get("entry").getResult());
        assertTrue(fails("numen permission list add Aria break"), "an entry is required");
        assertTrue(fails("numen permission list clear Aria break x"), "only add and remove");
    }

    @Test
    void consentTakesAnIdAndAnOptionalNote() {
        Map<String, ParsedArgument<CommandSourceStack, ?>> bare = runs("numen consent allow 42");
        assertEquals(42L, bare.get("id").getResult());
        Map<String, ParsedArgument<CommandSourceStack, ?>> noted = runs("numen consent deny 7 那是我的柱子 别动");
        assertEquals("那是我的柱子 别动", noted.get("note").getResult());
        assertEquals("小心点", runs("numen consent allow 7 小心点").get("note").getResult(), "允许也能附一句话");
        runs("numen consent remember 9");
        runs("numen consent deny 9");
        assertEquals("小心点", runs("numen consent remember 9 小心点").get("note").getResult());
        assertTrue(fails("numen consent allow"), "a request id is required");
        assertTrue(fails("numen consent maybe 3"));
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
        assertTrue(fails("numen drive Aria numen.task.status()", source(null).withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.ALL)), "drive is for ops");
    }

    /** 管理同伴的指令只给玩家:她召唤不了同伴、改不了权限、答不了征询、drive 不了别人。 */
    @Test
    void thePlayersVerbsAreNotHers() {
        for (String line : new String[]{"numen player summon Aria", "numen permission show Aria",
                "numen consent allow 42", "numen settings", "numen token list", "numen drive Aria numen.task.status()"}) {
            runs(line, console);
            assertTrue(fails(line, her), "she can reach " + line);
        }
        assertTrue(!dispatcher.getRoot().getChild(NumenCommands.ROOT).canUse(her), "she can use the /numen root");
        assertTrue(!dispatcher.getSmartUsage(dispatcher.getRoot(), her).containsKey(
                dispatcher.getRoot().getChild(NumenCommands.ROOT)), "her usage lists /numen");
    }

    /** 插件挂的一格只在它的句柄开着时在树里:撤回即时生效,不用重建树;撞名的在登记那一刻就抛。 */
    @Test
    void aPluggedVerbIsInTheTreeOnlyWhileItsHandleIsOpen() {
        var handle = NumenCommands.plug(net.minecraft.commands.Commands.literal("gt_live").executes(ctx -> 1));
        runs("numen gt_live");
        assertTrue(!dispatcher.getRoot().getChild(NumenCommands.ROOT).getChildren().isEmpty());
        assertTrue(fails("numen gt_live", her), "the root is still the players' only");
        assertThrows(IllegalStateException.class,
                () -> NumenCommands.plug(net.minecraft.commands.Commands.literal("gt_live")));
        assertThrows(IllegalStateException.class,
                () -> NumenCommands.plug(net.minecraft.commands.Commands.literal("permission")));

        handle.close();
        assertTrue(fails("numen gt_live"));
        assertTrue(dispatcher.getRoot().getChild(NumenCommands.ROOT).getChildren().stream()
                .noneMatch(n -> n.getName().equals("gt_live")));
        runs("numen permission show Aria");
    }

    /** 同名的一格挂两次:Brigadier 会悄悄并成一格,留下先来那一格的观众,所以当场抛出。 */
    @Test
    void aNameUnderNumenIsGraftedOnce() {
        assertThrows(IllegalStateException.class, () -> NumenCommands.graft(dispatcher,
                net.minecraft.commands.Commands.literal("permission")));
    }
}
