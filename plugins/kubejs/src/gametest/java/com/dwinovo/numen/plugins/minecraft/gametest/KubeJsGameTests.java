package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.plugin.PluginRoster;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import dev.latvian.mods.kubejs.KubeJSPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * KubeJS 在场时,服务端脚本里声明的 Numen 插件:她调得到脚本写的函数;改了脚本、{@code /reload} 之后她调到的是新写的,旧的函数不在了;
 * 一个声明出错的脚本插件在花名册里记为失败,不连累别的;脚本删了、重载,脚本插件整个撤回。都从入口调(她的 Lua 程序、真的 {@code /reload}),
 * 脚本写在运行目录的 {@code kubejs/server_scripts} 里。
 *
 * <p>只在挂着 KubeJS 的那一次跑批里跑({@code :plugins:kubejs:runGameTestServer},见插件的 build.gradle),套件 {@code numen_kubejs}。
 */
public class KubeJsGameTests {

    private static final String BATCH = "numen_kubejs";
    private static final String SCRIPT = "numen_gametest.js";

    /** 第一版:一个插件,一组一个函数,一种事件;另一个插件声明到一半抛了。 */
    private static final String FIRST = """
            NumenEvents.register(event => {
              event.plugin('gt_script', plugin => {
                plugin.eventType('gt_script_ping', false)
                plugin.guide('Test fixture guide: it greets people.')
                plugin.group('say', 'Test fixture: things she can say.', group => {
                  group.fn('hello', fn => fn
                    .summary('Greet someone by name.')
                    .param('who', 'string', 'The name.')
                    .returns('string')
                    .example('gt_script.say.hello("Alex")')
                    .run(call => 'hello ' + call.arg('who')))
                })
                plugin.describeEntity('mood', describer => describer
                  .field('gt_script_mood', 'string', 'How she feels, as a word.')
                  .countdownField('gt_script_cooldown', 'Seconds until she can act again.')
                  .everyTurn()
                  .read((body, entity) => entity.isPlayer() ? {gt_script_mood: 'calm', gt_script_cooldown: 100} : null))
              })
              event.plugin('gt_script_broken', plugin => {
                throw new Error('this plugin cannot be set up')
              })
            })
            """;

    /** 第二版:同一个插件换了一个函数(hello 没了),没有事件了;坏的那个也没了。 */
    private static final String SECOND = """
            NumenEvents.register(event => {
              event.plugin('gt_script', plugin => {
                plugin.group('say', 'Test fixture: things she can say.', group => {
                  group.fn('shout', fn => fn
                    .summary('Greet someone by name, loudly.')
                    .param('who', 'string', 'The name.')
                    .option('times', 'integer', 'How many times.', 'shout once')
                    .returns('string')
                    .example('gt_script.say.shout("Alex")')
                    .run(call => {
                      const times = call.option('times') == null ? 1 : call.option('times')
                      return ('HELLO ' + call.arg('who').toUpperCase() + ' ').repeat(times).trim()
                    }))
                })
              })
            })
            """;

    @BeforeBatch(batch = BATCH)
    public static void prepareKubejsBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    private static void script(String text) {
        try {
            Path file = KubeJSPaths.SERVER_SCRIPTS.resolve(SCRIPT);
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void unscript() {
        try {
            Files.deleteIfExists(KubeJSPaths.SERVER_SCRIPTS.resolve(SCRIPT));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 管理员的 {@code /reload}:数据包连同 KubeJS 的服务端脚本一起重载,异步,所以用例轮询它的结果。 */
    private static void reload(MinecraftServer server) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
    }

    private static PluginRoster.Plugin row(String id) {
        return NumenPlugins.roster().plugins().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    @GameTest(template = "numen:floor16", timeoutTicks = 200, batch = BATCH)
    public static void a_script_declares_a_plugin_and_a_reload_replaces_it(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        NumenPlayer her = spawnAt(helper, "gametest_kubejs_user", new BlockPos(3, 2, 3), false);
        AtomicReference<ToolRun> run = new AtomicReference<>();
        script(FIRST);
        reload(server);

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(ApiRegistry.function("gt_script.say.hello") != null,
                        "the script's plugin was not registered after /reload"))
                .thenExecute(() -> run.set(lua(her, "return gt_script.say.hello('Alex')")))
                .thenWaitUntil(() -> helper.assertTrue(run.get().succeeded()
                                && "hello Alex".equals(valueIn(run.get().reply()).getAsString()),
                        "she could not call the script's function: " + run.get().outcome()))
                .thenExecute(() -> {
                    var plugin = row("gt_script");
                    helper.assertTrue(plugin != null && plugin.source() == PluginRoster.Source.SCRIPT
                                    && plugin.status() == PluginRoster.Status.LOADED,
                            "the script plugin is not on the roster as loaded from a script: " + plugin);
                    var broken = row("gt_script_broken");
                    helper.assertTrue(broken != null && broken.status() == PluginRoster.Status.FAILED
                                    && broken.reason().contains("cannot be set up"),
                            "the plugin that threw is not marked failed with its reason: " + broken);
                    helper.assertTrue(com.dwinovo.numen.api.agent.inbox.EventTypes.isRegistered("gt_script_ping"),
                            "the script's event type was not registered");
                    helper.assertTrue("Test fixture guide: it greets people.".equals(ApiRegistry.guide("gt_script")),
                            "the script's guide was not registered");
                    // 脚本声明的"这只实体怎么样":每一轮问到的字段里有它,倒计时是整秒
                    var turn = Descriptions.everyTurn(Questions.ENTITY, her, her);
                    helper.assertTrue("calm".equals(turn.get("gt_script_mood")) && Long.valueOf(5).equals(turn.get("gt_script_cooldown")),
                            "the script's entity describer is not in what she is told every turn: " + turn);
                    script(SECOND);
                    reload(server);
                })
                .thenWaitUntil(() -> helper.assertTrue(ApiRegistry.function("gt_script.say.shout") != null,
                        "the new script's function did not appear after /reload"))
                .thenExecute(() -> run.set(lua(her, "return gt_script.say.shout('Alex', {times = 2})")))
                .thenWaitUntil(() -> helper.assertTrue(run.get().succeeded()
                                && "HELLO ALEX HELLO ALEX".equals(valueIn(run.get().reply()).getAsString()),
                        "she could not call the new function: " + run.get().outcome()))
                .thenExecute(() -> run.set(lua(her, "return gt_script.say.hello('Alex')")))
                .thenWaitUntil(() -> helper.assertTrue(!run.get().succeeded() && "no_function".equals(run.get().kind()),
                        "the old function is still there after the script changed: " + run.get().outcome()))
                .thenExecute(() -> {
                    helper.assertTrue(ApiRegistry.function("gt_script.say.hello") == null, "the old function stayed registered");
                    helper.assertTrue(!com.dwinovo.numen.api.agent.inbox.EventTypes.isRegistered("gt_script_ping"),
                            "the old script's event type stayed registered");
                    helper.assertTrue(ApiRegistry.guide("gt_script") == null, "the old script's guide stayed registered");
                    helper.assertTrue(!Descriptions.everyTurn(Questions.ENTITY, her, her).containsKey("gt_script_mood"),
                            "the old script's entity describer stayed registered");
                    helper.assertTrue(row("gt_script_broken") == null, "the plugin of the old script stayed on the roster");
                    unscript();
                    reload(server);
                })
                .thenWaitUntil(() -> helper.assertTrue(row("gt_script") == null && ApiRegistry.function("gt_script.say.shout") == null,
                        "deleting the script did not withdraw its plugin"))
                .thenExecute(() -> CompanionFactory.despawn(server, her))
                .thenSucceed();
    }

    private static final String BATCH_RANGED = "numen_kubejs_ranged";
    private static final String RANGED_SCRIPT = "numen_gametest_ranged.js";

    /** 一根烈焰棒当"枪":命中扫描,总是现成的,射出去就把目标收走。 */
    private static final String BLASTER = """
            NumenEvents.register(event => {
              event.plugin('gt_ranged', plugin => {
                plugin.rangedWeapon('blaster', weapon => weapon
                  .handles(stack => stack.id == 'minecraft:blaze_rod')
                  .readiness((body, stack) => 'ready')
                  .hitscan(30)
                  .standoff(3, 14)
                  .fire((body, stack, target) => {
                    target.kill(target.level)
                    return true
                  }))
              })
            })
            """;

    @BeforeBatch(batch = BATCH_RANGED)
    public static void prepareRangedBatch(ServerLevel level) {
        settleWorld(level, Difficulty.NORMAL, MIDNIGHT);
    }

    /**
     * 脚本里声明的远程武器:没有脚本时一根烈焰棒什么也不是(她挑不到远程武器);脚本声明了、{@code /reload} 之后,攻击任务挑它、站进它
     * 的环、用它的命中扫描瞄准,调脚本写的 fire 把目标放倒;删掉脚本再 {@code /reload},它又不在了。
     */
    @GameTest(template = "numen:floor16", timeoutTicks = 200, batch = BATCH_RANGED)
    public static void a_script_declared_ranged_weapon_is_used_by_the_attack_task(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_kubejs_shooter", new BlockPos(2, 2, 8), false);
        her.getInventory().clearContent();
        her.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLAZE_ROD));
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        BlockPos at = helper.absolutePos(new BlockPos(11, 2, 8));
        zombie.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        helper.assertTrue(com.dwinovo.numen.plugins.minecraft.combat.Loadout.forTarget(her, zombie).ranged() == null,
                "she found a ranged weapon in a blaze rod before any script provided one");
        try {
            Files.writeString(KubeJSPaths.SERVER_SCRIPTS.resolve(RANGED_SCRIPT), BLASTER);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        reload(server);

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(com.dwinovo.numen.plugins.minecraft.combat.Loadout.forTarget(her, zombie).ranged() != null,
                        "the script's ranged weapon was not provided after /reload"))
                .thenExecute(() -> lua(her, "minecraft.fight.attack(" + ref(zombie) + ")"))
                .thenWaitUntil(() -> helper.assertTrue(zombie.isRemoved() || zombie.isDeadOrDying(),
                        "the script's fire never brought the zombie down"))
                .thenExecute(() -> {
                    try {
                        Files.deleteIfExists(KubeJSPaths.SERVER_SCRIPTS.resolve(RANGED_SCRIPT));
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                    reload(server);
                })
                .thenWaitUntil(() -> helper.assertTrue(com.dwinovo.numen.plugins.minecraft.combat.Loadout.forTarget(her, her).ranged() == null,
                        "the script's ranged weapon stayed after the script was deleted"))
                .thenExecute(() -> CompanionFactory.despawn(server, her))
                .thenSucceed();
    }

    /** 另一批:脚本重载会换掉整批脚本,和上一个用例各占一批,不并行抢 {@code /reload}。 */
    private static final String KNOWLEDGE_BATCH = "numen_kubejs_knowledge";
    private static final String KNOWLEDGE_SCRIPT = "numen_gametest_knowledge.js";

    /** 一个插件用普通的函数组登记两个物品查询:说明(字符串列表)与哪台机器做它(字符串)。 */
    private static final String KNOWLEDGE = """
            NumenEvents.register(event => {
              event.plugin('gt_pack', plugin => {
                plugin.group('lookup', 'Test fixture: what the pack knows about items.', group => {
                  group.fn('info', fn => fn
                    .summary('How the pack wants the item used.')
                    .param('item', 'item', 'The item.')
                    .returns('string[]')
                    .run(call => call.arg('item') == 'minecraft:stick' ? ['Feed sticks to the Flux Press.'] : []))
                  group.fn('machine', fn => fn
                    .summary('Which machine of the pack makes the item.')
                    .param('item', 'item', 'The item.')
                    .returns('string')
                    .run(call => call.arg('item') == 'minecraft:stick' ? 'gt_pack:flux_press' : ''))
                })
              })
            })
            """;

    @BeforeBatch(batch = KNOWLEDGE_BATCH)
    public static void prepareKnowledgeBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /**
     * 整合包作者在脚本里用普通的函数组登记物品查询:她调 {@code gt_pack.lookup.info}、{@code gt_pack.lookup.machine} 得到脚本写的答复;
     * 删了脚本、重载,函数撤回。从入口调(她的 Lua 程序、真的 {@code /reload})。
     */
    @GameTest(template = "numen:floor16", timeoutTicks = 200, batch = KNOWLEDGE_BATCH)
    public static void a_script_registers_item_lookups_as_ordinary_functions(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        NumenPlayer her = spawnAt(helper, "gametest_kubejs_reader", new BlockPos(3, 2, 3), false);
        AtomicReference<ToolRun> run = new AtomicReference<>();
        try {
            Path file = KubeJSPaths.SERVER_SCRIPTS.resolve(KNOWLEDGE_SCRIPT);
            Files.createDirectories(file.getParent());
            Files.writeString(file, KNOWLEDGE);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        reload(server);

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(ApiRegistry.function("gt_pack.lookup.machine") != null,
                        "the script's lookups were not registered after /reload"))
                .thenExecute(() -> run.set(lua(her, """
                        local notes = gt_pack.lookup.info('minecraft:stick')
                        return notes[1] .. '|' .. gt_pack.lookup.machine('minecraft:stick')
                        """)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(run.get().receipt() != null && run.get().ranToTheEnd(),
                            "the lookups failed: " + run.get().receipt());
                    var merged = run.get().data().get("returned");
                    helper.assertTrue(merged != null && merged.isJsonPrimitive()
                                    && "Feed sticks to the Flux Press.|gt_pack:flux_press"
                                            .equals(merged.getAsString()),
                            "the script's lookups did not answer as written: " + run.get().receipt());
                })
                .thenExecute(() -> {
                    try {
                        Files.deleteIfExists(KubeJSPaths.SERVER_SCRIPTS.resolve(KNOWLEDGE_SCRIPT));
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                    reload(server);
                })
                .thenWaitUntil(() -> helper.assertTrue(ApiRegistry.function("gt_pack.lookup.machine") == null
                                && ApiRegistry.function("gt_pack.lookup.info") == null,
                        "deleting the script did not withdraw its lookups"))
                .thenExecute(() -> CompanionFactory.despawn(server, her))
                .thenSucceed();
    }
}
