package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import net.minecraft.world.entity.EntitySpawnReason;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.api.entity.Look;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.scene.Scene;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.scene.SceneService;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.plugins.minecraft.Constants;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 她想看的时候,服务端把那一块世界的数据打成一份场景发给主人的客户端(body 0015):场景经座位({@code scene/get})取来、解码回来,
 * 盒子、方块、告示牌的字、实体、谁在看都对得上;拍不了的是一句说明原因的拒绝;答复的那一刻她闲着就看一眼再转回来,有活占着身体就不动头。
 * 请求都经主人客户端的座位({@code OwnerSeat})走服务端真实的入口。
 */
public class SceneGameTests {

    private static final String BATCH = "numen_scene";
    /** 场地里她站的位置:十六格见方的场地正中(再外一圈是屏障墙)。 */
    private static final BlockPos HERE = new BlockPos(8, 2, 8);

    @BeforeBatch(batch = BATCH)
    public static void prepareBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 她、她的主人、主人坐上她的座位的客户端。 */
    private record Seated(NumenPlayer her, ServerPlayer owner, OwnerSeat seat) {

        /** 座位上有人了才算数:每刻把服务端发来的消息交给客户端,等座位坐上。 */
        void awaitSeat(GameTestHelper helper) {
            seat.pump();
            Checks.assertTrue(helper, seat.seated(), "her seat is not open");
        }

        /** 向她的座位要一份场景;答复到了就写进 {@code into}。 */
        void ask(AtomicReference<SceneReply> into, String target, String view, Integer range) {
            seat.client.scene(her.getUUID(), SceneRequest.parse(target, view, range)).thenAccept(into::set);
        }

        /** 同上,答复写进返回的新引用。 */
        AtomicReference<SceneReply> ask(String target, String view, Integer range) {
            AtomicReference<SceneReply> reply = new AtomicReference<>();
            ask(reply, target, view, range);
            return reply;
        }

        void leave(GameTestHelper helper) {
            seat.leave(owner, her);
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        }
    }

    private static Seated seated(GameTestHelper helper, String name, BlockPos rel) {
        NumenPlayer her = spawnAt(helper, name, rel, false);
        ServerPlayer owner = presentOwner(helper, her, name + "_owner");
        return new Seated(her, owner, OwnerSeat.sit(her, owner, name));
    }

    /** 答复到了的场景,解码回来;拒绝是失败,带着原因。 */
    private static Scene decoded(GameTestHelper helper, AtomicReference<SceneReply> reply) {
        Checks.assertTrue(helper, reply.get() instanceof SceneReply.Delivered, "no scene came back: " + reply.get());
        return Scene.decode(((SceneReply.Delivered) reply.get()).scene(), helper.getLevel().registryAccess());
    }

    private static String refusedWith(GameTestHelper helper, AtomicReference<SceneReply> reply) {
        Checks.assertTrue(helper, reply.get() instanceof SceneReply.Refused, "the request was not refused: " + reply.get());
        return ((SceneReply.Refused) reply.get()).why();
    }

    private static Cow cow(GameTestHelper helper, BlockPos rel) {
        Cow cow = EntityTypes.COW.create(helper.getLevel(), EntitySpawnReason.STRUCTURE);
        BlockPos at = helper.absolutePos(rel);
        cow.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        cow.setNoAi(true);
        helper.getLevel().addFreshEntity(cow);
        return cow;
    }

    /** 盒子在世界高度里夹过之后的竖直边长。 */
    private static int heightOf(ServerLevel level, int centerY, int range) {
        return Math.min(level.getMaxY(), centerY + range) - Math.max(level.getMinY(), centerY - range) + 1;
    }

    // ---- 场景的内容 ----

    /**
     * 她站在场地中间,身边摆了几种方块、一块写了字的告示牌、一头起了名字的牛。不指定目标取一份,解码回来:盒子的大小与位置、摆的方块在对的格子里、
     * 告示牌的标签带着字、牛在实体里且代号与名字同 {@code EntityLabel} 的一致、主角是她、没有目标。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void a_scene_over_her_seat_decodes_into_the_world_around_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Seated owner = seated(helper, "gametest_viewer", HERE);
        BlockPos stone = helper.absolutePos(new BlockPos(10, 2, 8));
        BlockPos planks = helper.absolutePos(new BlockPos(10, 3, 8));
        BlockPos sign = helper.absolutePos(new BlockPos(8, 2, 11));
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(planks, Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
        ((SignBlockEntity) level.getBlockEntity(sign)).updateText(text -> text.asMutable().setLine(0, Component.literal("hello numen")).asImmutable(), net.minecraft.world.level.block.entity.SignTextSlot.FRONT);
        Cow cow = cow(helper, new BlockPos(8, 2, 4));
        cow.setCustomName(Component.literal("Bessie"));
        AtomicReference<SceneReply> reply = new AtomicReference<>();
        Vec3[] eyes = new Vec3[1];
        float[] facing = new float[2];

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    eyes[0] = owner.her().getEyePosition();
                    facing[0] = owner.her().getYRot();
                    facing[1] = owner.her().getXRot();
                    owner.ask(reply, null, "behind", 6);
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    Checks.assertTrue(helper, reply.get() != null, "the scene has not come back");
                })
                .thenExecute(() -> {
                    Scene scene = decoded(helper, reply);
                    BlockPos at = owner.her().blockPosition();
                    int height = heightOf(level, at.getY(), 6);
                    Checks.assertTrue(helper, scene.dimension().equals(level.dimension()), "wrong dimension " + scene.dimension());
                    Checks.assertTrue(helper, scene.dimensionType().equals(level.dimensionTypeRegistration()),
                            "wrong dimension type " + scene.dimensionType());
                    Checks.assertTrue(helper, scene.sizeX() == 13 && scene.sizeZ() == 13 && scene.sizeY() == height,
                            "wrong box size " + scene.sizeX() + "x" + scene.sizeY() + "x" + scene.sizeZ() + ", wanted 13x" + height + "x13");
                    Checks.assertTrue(helper, scene.min().getX() == at.getX() - 6 && scene.min().getZ() == at.getZ() - 6
                                    && scene.min().getY() == Math.max(level.getMinY(), at.getY() - 6),
                            "wrong box corner " + scene.min() + " around " + at);
                    Checks.assertTrue(helper, scene.blockAt(stone).is(Blocks.STONE), "the stone is " + scene.blockAt(stone));
                    Checks.assertTrue(helper, scene.blockAt(planks).is(Blocks.OAK_PLANKS), "the planks are " + scene.blockAt(planks));
                    Checks.assertTrue(helper, scene.blockAt(sign).is(Blocks.OAK_SIGN), "the sign is " + scene.blockAt(sign));
                    Checks.assertTrue(helper, scene.blockAt(at.above()).isAir(), "the air at her head is " + scene.blockAt(at.above()));
                    Checks.assertTrue(helper, scene.blockAt(at.east(50)).isAir(), "outside the box is not air");
                    Checks.assertTrue(helper, scene.blockEntities().stream().anyMatch(entry -> entry.pos().equals(sign)
                                    && entry.tag().toString().contains("hello numen")),
                            "the sign's label does not carry its words: " + scene.blockEntities());
                    String label = EntityLabel.of(cow);
                    Scene.Entity seen = scene.entities().stream().filter(entity -> entity.id().equals(label)).findFirst().orElse(null);
                    Checks.assertTrue(helper, seen != null, "the cow " + label + " is not among the entities: "
                            + scene.entities().stream().map(Scene.Entity::id).toList());
                    Checks.assertTrue(helper, seen.name().equals(EntityLabel.name(cow)), "the cow is called '" + seen.name()
                            + "', not '" + EntityLabel.name(cow) + "'");
                    Checks.assertTrue(helper, seen.packets().stream().anyMatch(packet -> packet instanceof ClientboundAddEntityPacket add
                            && add.getId() == cow.getId()), "the cow's entry does not carry its appearing packet");
                    Checks.assertTrue(helper, scene.entities().stream().anyMatch(entity -> entity.id().equals(EntityLabel.of(owner.her()))),
                            "she is not among the entities");
                    Checks.assertTrue(helper, scene.omitted() == 0, scene.omitted() + " entities were left out");
                    Scene.Viewpoint her = scene.her();
                    Checks.assertTrue(helper, her.entityId() == owner.her().getId() && her.x() == eyes[0].x && her.y() == eyes[0].y
                                    && her.z() == eyes[0].z && her.yaw() == facing[0] && her.pitch() == facing[1],
                            "the one looking is not her, with her eyes and her facing: " + her);
                    Checks.assertTrue(helper, scene.focus() instanceof Scene.Focus.None, "a target was recorded: " + scene.focus());
                    Checks.assertFalse(helper, scene.partlyUnloaded(), "the box was said to reach unloaded chunks");
                    Checks.assertTrue(helper, !scene.biomes().isEmpty() && scene.columns().length == 13 * 13, "the biomes are missing");
                    Constants.LOG.info("[numen-sample] scene around her: {} blocks in palette, {} block entities, {} entities",
                            scene.blocks().size(), scene.blockEntities().size(), scene.entities().size());
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    // ---- 中心 ----

    /**
     * 目标是那头牛的代号、是一个坐标、是在眼睛视角下近处的那头牛:盒子的中心各自是对的(前两个是目标,眼睛视角是她自己),
     * 目标按它的种类记在场景里(牛的网络编号、那一格)。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void a_scene_is_centred_on_its_target_or_on_her_eyes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Seated owner = seated(helper, "gametest_centred", HERE);
        Cow cow = cow(helper, new BlockPos(12, 2, 4));
        BlockPos cell = helper.absolutePos(new BlockPos(3, 2, 3));
        Cow near = cow(helper, new BlockPos(8, 2, 5));
        List<AtomicReference<SceneReply>> replies = new java.util.ArrayList<>();

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    replies.add(owner.ask(EntityLabel.of(cow), "above", 5));
                    replies.add(owner.ask(cell.getX() + " " + cell.getY() + " " + cell.getZ(), "behind", 4));
                    replies.add(owner.ask(EntityLabel.of(near), "eyes", 8));
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    Checks.assertTrue(helper, replies.stream().allMatch(reply -> reply.get() != null), "not every scene has come back");
                })
                .thenExecute(() -> {
                    Scene onCow = decoded(helper, replies.get(0));
                    BlockPos cowAt = cow.blockPosition();
                    Checks.assertTrue(helper, onCow.min().getX() == cowAt.getX() - 5 && onCow.min().getZ() == cowAt.getZ() - 5
                                    && onCow.sizeX() == 11 && onCow.sizeY() == heightOf(level, cowAt.getY(), 5),
                            "the box is not centred on the cow at " + cowAt + ": " + onCow.min() + " " + onCow.sizeX() + "x" + onCow.sizeY());
                    Checks.assertTrue(helper, onCow.focus() instanceof Scene.Focus.OnEntity entity && entity.entityId() == cow.getId(),
                            "the focus is not the cow: " + onCow.focus());

                    Scene onCell = decoded(helper, replies.get(1));
                    Checks.assertTrue(helper, onCell.min().getX() == cell.getX() - 4 && onCell.min().getZ() == cell.getZ() - 4
                                    && onCell.sizeX() == 9 && onCell.sizeY() == heightOf(level, cell.getY(), 4),
                            "the box is not centred on " + cell + ": " + onCell.min() + " " + onCell.sizeX() + "x" + onCell.sizeY());
                    Checks.assertTrue(helper, onCell.focus() instanceof Scene.Focus.OnCell at && at.pos().equals(cell),
                            "the focus is not the cell: " + onCell.focus());

                    Scene fromEyes = decoded(helper, replies.get(2));
                    BlockPos herAt = owner.her().blockPosition();
                    Checks.assertTrue(helper, fromEyes.min().getX() == herAt.getX() - 8 && fromEyes.min().getZ() == herAt.getZ() - 8
                                    && fromEyes.sizeX() == 17,
                            "the box is not centred on her: " + fromEyes.min() + " " + fromEyes.sizeX());
                    Checks.assertTrue(helper, fromEyes.focus() instanceof Scene.Focus.OnEntity entity && entity.entityId() == near.getId(),
                            "the eyes view lost the cow it looks at: " + fromEyes.focus());
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    // ---- 拒绝 ----

    /**
     * 拍不了的几种:代号此刻找不到、代号撞码、坐标所在的区块没加载、眼睛视角而目标太远。每一种都是一句写给她读的话,说清是什么。
     * 写不成请求的(越界的 {@code range}、不认识的视角、目标写得不对)在客户端读请求时就被拒了,见 {@code SceneRequestTest}。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void a_scene_that_cannot_be_taken_is_refused_with_the_reason(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Seated owner = seated(helper, "gametest_refused", HERE);
        Cow far = cow(helper, new BlockPos(8, 2, 1));
        UUID first = UUID.fromString("abcdef01-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("abcdef02-0000-0000-0000-000000000002");
        for (UUID uuid : new UUID[] {first, second}) {
            Cow twin = EntityTypes.COW.create(level, EntitySpawnReason.STRUCTURE);
            twin.setUUID(uuid);
            twin.setNoAi(true);
            BlockPos at = helper.absolutePos(new BlockPos(3, 2, 3));
            twin.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
            level.addFreshEntity(twin);
        }
        List<AtomicReference<SceneReply>> replies = new java.util.ArrayList<>();

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    replies.add(owner.ask("cow@000000", null, null));
                    replies.add(owner.ask("cow@abcdef", null, null));
                    replies.add(owner.ask("30000000 64 0", null, null));
                    replies.add(owner.ask(EntityLabel.of(far), "eyes", 6));
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    Checks.assertTrue(helper, replies.stream().allMatch(reply -> reply.get() != null), "not every answer has come back");
                })
                .thenExecute(() -> {
                    Checks.assertTrue(helper, refusedWith(helper, replies.get(0)).equals("no cow@000000 nearby"),
                            "a code nobody has: " + replies.get(0).get());
                    String clash = refusedWith(helper, replies.get(1));
                    Checks.assertTrue(helper, clash.contains("cow@abcdef names 2 entities at once"), "a code two share: " + clash);
                    String unloaded = refusedWith(helper, replies.get(2));
                    Checks.assertTrue(helper, unloaded.contains("30000000 64 0") && unloaded.contains("is not loaded"), "an unloaded cell: " + unloaded);
                    String tooFar = refusedWith(helper, replies.get(3));
                    int away = Math.abs(far.blockPosition().getZ() - owner.her().blockPosition().getZ());
                    Checks.assertTrue(helper, tooFar.contains(EntityLabel.of(far) + " is " + away + " blocks away")
                                    && tooFar.contains("range 6") && tooFar.contains("behind or above"),
                            "an eyes view of a target out of range: " + tooFar);
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    // ---- 看一眼 ----

    /** 看一眼用的:水平偏离出发时朝向多少度(正是转向右、负是转向左)。 */
    private static float offset(NumenPlayer her, float home) {
        return Mth.wrapDegrees(her.getYRot() - home);
    }

    /**
     * 她闲着、没指定目标:答复之后她先朝左转约六十度、再朝右转约六十度,最后回到原来的朝向与俯仰。
     * 观察的是身体每刻的朝向,没有为测试开后门。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void an_idle_body_looks_left_then_right_and_back_after_a_scene_is_taken(GameTestHelper helper) {
        Seated owner = seated(helper, "gametest_glance", HERE);
        AtomicReference<SceneReply> reply = new AtomicReference<>();
        float[] home = new float[2];
        float[] seen = {0, 0};
        float[] first = {0};

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    home[0] = owner.her().getYRot();
                    home[1] = owner.her().getXRot();
                    owner.ask(reply, null, null, null);
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    float turned = offset(owner.her(), home[0]);
                    seen[0] = Math.min(seen[0], turned);
                    seen[1] = Math.max(seen[1], turned);
                    if (first[0] == 0 && Math.abs(turned) > 1) {
                        first[0] = turned;
                    }
                    Checks.assertTrue(helper, reply.get() instanceof SceneReply.Delivered, "the scene has not come back");
                    Checks.assertTrue(helper, seen[0] <= -59.9F && seen[1] >= 59.9F,
                            "she has not looked both ways yet: from " + seen[0] + " to " + seen[1] + " degrees");
                    Checks.assertTrue(helper, Math.abs(turned) < 0.05F && Math.abs(owner.her().getXRot() - home[1]) < 0.05F,
                            "she has not turned back to where she was facing: " + turned + " degrees off");
                })
                .thenExecute(() -> {
                    Checks.assertTrue(helper, first[0] < 0, "she did not look left first");
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    /**
     * 她闲着、指定了一头牛:她朝牛转过去、停约半秒、再回到原来的朝向与俯仰。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void an_idle_body_looks_at_the_target_for_half_a_second_and_back(GameTestHelper helper) {
        Seated owner = seated(helper, "gametest_stare", HERE);
        Cow cow = cow(helper, new BlockPos(14, 2, 8));
        AtomicReference<SceneReply> reply = new AtomicReference<>();
        float[] home = new float[2];
        float[] toward = new float[1];
        int[] facing = {0};
        boolean[] arrived = {false};

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    home[0] = owner.her().getYRot();
                    home[1] = owner.her().getXRot();
                    Vec3 eye = owner.her().getEyePosition();
                    Vec3 at = cow.getBoundingBox().getCenter();
                    toward[0] = Look.yawOf(at.x - eye.x, at.z - eye.z);
                    owner.ask(reply, EntityLabel.of(cow), null, null);
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    if (Math.abs(Mth.wrapDegrees(owner.her().getYRot() - toward[0])) < 0.5F) {
                        arrived[0] = true;
                        facing[0]++;
                    }
                    Checks.assertTrue(helper, reply.get() instanceof SceneReply.Delivered, "the scene has not come back");
                    Checks.assertTrue(helper, arrived[0], "she has not turned to the cow yet: she faces " + owner.her().getYRot()
                            + ", the cow is at " + toward[0]);
                    Checks.assertTrue(helper, Math.abs(offset(owner.her(), home[0])) < 0.05F && Math.abs(owner.her().getXRot() - home[1]) < 0.05F,
                            "she has not turned back to where she was facing");
                })
                .thenExecute(() -> {
                    Checks.assertTrue(helper, facing[0] >= 8 && facing[0] <= 16, "she looked at the cow for " + facing[0] + " ticks, not about half a second");
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    /** 她手上有一件占着身体的活(站着等):取场景时这个姿态不动她的头。 */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void a_body_held_by_a_job_does_not_turn_its_head_for_a_scene(GameTestHelper helper) {
        Seated owner = seated(helper, "gametest_busy", HERE);
        AtomicReference<SceneReply> reply = new AtomicReference<>();
        float[] home = new float[2];
        long[] since = {0};
        boolean[] moved = {false};

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    lua(owner.her(), "minecraft.time.wait(10)");
                    home[0] = owner.her().getYRot();
                    home[1] = owner.her().getXRot();
                    owner.ask(reply, null, null, null);
                    since[0] = helper.getTick();
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    moved[0] |= Math.abs(offset(owner.her(), home[0])) > 0.01F || Math.abs(owner.her().getXRot() - home[1]) > 0.01F;
                    Checks.assertTrue(helper, reply.get() instanceof SceneReply.Delivered, "the scene has not come back");
                    Checks.assertTrue(helper, helper.getTick() >= since[0] + 60, "still watching her head");
                })
                .thenExecute(() -> {
                    Checks.assertFalse(helper, moved[0], "her head turned while a job held her body");
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    /** 看到一半来了一件占着身体的活:她停在那里,不去恢复朝向,头已经归那件活了。 */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void a_job_that_arrives_mid_glance_keeps_her_head_where_it_was(GameTestHelper helper) {
        Seated owner = seated(helper, "gametest_cut", HERE);
        AtomicReference<SceneReply> reply = new AtomicReference<>();
        float[] home = new float[1];
        float[] frozen = new float[1];
        long[] since = {0};
        boolean[] drifted = {false};

        steps(helper)
                .thenWaitUntil(() -> owner.awaitSeat(helper))
                .thenExecute(() -> {
                    home[0] = owner.her().getYRot();
                    owner.ask(reply, null, null, null);
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    Checks.assertTrue(helper, Math.abs(offset(owner.her(), home[0])) > 20.0F, "she has not started to look yet");
                })
                .thenExecute(() -> {
                    lua(owner.her(), "minecraft.time.wait(10)");
                    frozen[0] = owner.her().getYRot();
                    since[0] = helper.getTick();
                })
                .thenWaitUntil(() -> {
                    owner.seat().pump();
                    drifted[0] |= Math.abs(Mth.wrapDegrees(owner.her().getYRot() - frozen[0])) > 4.0F;
                    Checks.assertTrue(helper, helper.getTick() >= since[0] + 60, "still watching her head");
                })
                .thenExecute(() -> {
                    // 顶掉它的那一刻颈部还带着角速度,最多再滑过一小段;之后头就不再动,也没有回到原来的朝向
                    Checks.assertFalse(helper, drifted[0], "her head kept turning after the job took her body");
                    Checks.assertTrue(helper, Math.abs(offset(owner.her(), home[0])) > 20.0F, "she turned back although the job held her body");
                    owner.leave(helper);
                })
                .thenSucceed();
    }

    // ---- 取一份要多久、多大 ----

    /** 八种方块里哪一种,由坐标定:混过的哈希,邻格之间没有规律,压不出比真实地形更好的比例。 */
    private static BlockState noisy(int x, int y, int z) {
        Block[] blocks = {Blocks.STONE, Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COBBLESTONE, Blocks.GRAVEL, Blocks.OAK_LOG,
                Blocks.COAL_ORE, Blocks.DEEPSLATE};
        int hash = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        hash ^= hash >>> 16;
        hash *= 0x85ebca6b;
        hash ^= hash >>> 13;
        return blocks[Math.floorMod(hash, blocks.length)].defaultBlockState();
    }

    /**
     * 取一份的代价:离真玩家很远的一处没人钉的地方,她脚下三十二层都是八种方块乱铺的(盒子的下半是满的,压缩最差),取 {@code range} 12 与 32
     * 各两次(第一次是冷的),把耗时(读世界加编码,主线程上)与编码后的大小打进日志。耗时只记不判:断言的是取到了、解码回来盒子对得上。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = BATCH)
    public static void the_cost_of_a_scene_is_logged_for_a_small_and_a_large_range(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos near = helper.absolutePos(BlockPos.ZERO);
        // 场地东面很远、按场地在批里的位置拉开,总在世界边界之内:同一用例铺几份并行时也互不踩
        int chunkX = (near.getX() + 4096 + Math.floorMod(near.getX(), 8192) * 2) >> 4;
        int chunkZ = (near.getZ() + 4096 + Math.floorMod(near.getZ(), 8192) * 2) >> 4;
        int y = 100;
        BlockPos centre = new BlockPos(chunkX * 16 + 8, y, chunkZ * 16 + 8);

        steps(helper)
                .thenExecute(() -> {
                    // 区块先阻塞着生成完(见 GameTestKit.generateChunks),填、拉起她、取,都在这一刻里,没有区块在其间被收走
                    generateChunks(level, centre, 2);
                    for (int x = centre.getX() - 32; x <= centre.getX() + 32; x++) {
                        for (int z = centre.getZ() - 32; z <= centre.getZ() + 32; z++) {
                            for (int dy = -32; dy < 0; dy++) {
                                level.setBlock(new BlockPos(x, y + dy, z), noisy(x, dy, z), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                            }
                        }
                    }
                    NumenPlayer her = Bodies.spawn(level.getServer(), UUID.randomUUID(), "gametest_cost", UUID.randomUUID(), level,
                            new Vec3(centre.getX() + 0.5, y, centre.getZ() + 0.5));
                    presentOwner(helper, her, "gametest_cost_owner");
                    for (int range : new int[] {12, 32}) {
                        String cold = null;
                        String warm = null;
                        Scene scene = null;
                        for (int run = 0; run < 2; run++) {
                            long began = System.nanoTime();
                            SceneReply reply = SceneService.answer(level.getServer(), her.getUUID(), SceneRequest.parse(null, null, range));
                            double millis = (System.nanoTime() - began) / 1.0e6;
                            Checks.assertTrue(helper, reply instanceof SceneReply.Delivered, "no scene: " + reply);
                            String encoded = ((SceneReply.Delivered) reply).scene();
                            scene = Scene.decode(encoded, level.registryAccess());
                            String line = String.format("%.1f ms, %d characters", millis, encoded.length());
                            if (run == 0) {
                                cold = line;
                            } else {
                                warm = line;
                            }
                        }
                        Checks.assertTrue(helper, scene.sizeX() == 2 * range + 1 && scene.sizeZ() == 2 * range + 1
                                        && scene.sizeY() == 2 * range + 1, "the box is " + scene.sizeX() + "x" + scene.sizeY() + "x" + scene.sizeZ());
                        Checks.assertFalse(helper, scene.partlyUnloaded(), "part of the box was not loaded");
                        Constants.LOG.info("[numen-scene] range={} box={}x{}x{} palette={} entities={} first: {}; second: {}",
                                range, scene.sizeX(), scene.sizeY(), scene.sizeZ(), scene.blocks().size(), scene.entities().size(), cold, warm);
                    }
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }
}
