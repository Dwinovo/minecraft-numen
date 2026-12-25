package com.dwinovo.numen.plugins.minecraft.task.build;

import com.dwinovo.numen.plugins.minecraft.nav.Terrain;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.plugins.minecraft.build.BuildStates;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * 单格判据的唯一出处:这一格能不能动、该不该动、是不是注定动不了。
 * 施工循环、轮扫对账与材料报价三处共用——判据分叉的直接后果就是
 * "报价索要永远不会被放置的格子的材料"那类账目谎言,只此一份。
 */
final class BuildCellRules {

    private final NumenPlayer player;
    private final BuildTaskRecord r;

    BuildCellRules(NumenPlayer player, BuildTaskRecord r) {
        this.player = player;
        this.r = r;
    }

    /**
     * 只读已加载区块的取态——未加载处当空气。
     *
     * <p>{@code level.getBlockState} 在服务端会<b>同步生成区块</b>(它内部要的是 FULL
     * 状态,拿不到就现场生成)。判定这一族的读点要么在开工前置上(盘料得扫全图纸),
     * 要么在每刻的热路径上——一个远处锚点就能让她把图纸覆盖的所有区块现场生成一遍,
     * 玩家看到的是一次可见卡顿。轮扫那处本来就用的是钳制视图,这几处得跟上同一条纪律,
     * 否则六个读点里只挡住了一个。
     */
    BlockState peek(BlockPos pos) {
        return Terrain.of(player).state(pos);
    }

    static boolean isAirTarget(BuildTaskRecord.Target target) {
        return target.block() == net.minecraft.world.level.block.Blocks.AIR;
    }

    /**
     * 这一格涉及液体:要的是水或岩浆,或要的是空气而现在立着的是液体(排水)。她不放液体,手也挖不掉水,所以不去动,回执单列 {@code liquid}。
     * 判据只此一处:挑格({@link BuildSurvey})、施工、回执都问它。
     */
    static boolean leavesLiquid(BuildTaskRecord.Target target, BlockState current) {
        return target.liquid() || (isAirTarget(target) && current.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock);
    }

    /** 计费判据在 {@link BuildTaskRecord.Target#costsMaterial()}——盘点工具与这里共用。 */
    boolean costsMaterial(BuildTaskRecord.Target target) {
        return !isAirTarget(target) && target.costsMaterial();
    }

    /**
     * 这一格本档不让动吗——让路的判定只有这一处。
     *
     * <p>不让动的格子<b>不进待建集、也算作了结</b>。若只是"放的时候跳过",它
     * 会排进队列、轮到时放不下去,白占一次轮次,而那一格从一开始就注定动不了。
     *
     * <p>让路的档位管"石头挡路要不要顶掉";这一格上的东西许不许清、这一格许不许放,
     * 问权限层——带方块实体的箱子、别人的地、观察模式,都是它的裁决,这里不另设判据。
     * 要问主人的在开工前整批问过({@link #actionsFor});主人答应的这时已是放行,拒绝的仍不许。
     * 双格方块连另一半一起问:任一半不许清就都不动。
     */
    boolean blockedByMode(BuildTaskRecord.Target target) {
        return blocked(target, false);
    }

    /**
     * 这一格不去动吗:{@link #blockedByMode} 去掉"要问主人"的那一种——问了才知道答不答应,所以还算要做的格。数还剩什么、受理前
     * 看放得进去的有没有({@link BuildSurvey}),问的是它;开工前整批问过主人之后,施工逐格问 {@link #blockedByMode}。
     */
    boolean refused(BuildTaskRecord.Target target) {
        return blocked(target, true);
    }

    /**
     * 这一格本档就不去动吗,不问任何人:没有物品能放出它、不放液体也排不掉、让路的档位不让顶掉。真动手时许不许由她的手去问权限层
     * ({@link com.dwinovo.numen.api.entity.BlockWriter}),施工里动手前复查的只是这一处。
     */
    boolean cannotBePlaced(BuildTaskRecord.Target target) {
        if (target.noItem()) {
            return true;   // 没有物品能放出它:不去动,回执单列一组(权限层不必替一件放不出来的事裁决)
        }
        BlockState current = peek(target.pos());
        if (leavesLiquid(target, current)) {
            return true;   // 不放液体、也排不掉:不去动,回执单列 liquid
        }
        return !target.mode().allows(current, target.desiredState());
    }

    private boolean blocked(BuildTaskRecord.Target target, boolean askIsOpen) {
        if (cannotBePlaced(target)) {
            return true;
        }
        BlockState current = peek(target.pos());
        if (target.matches(current)) {
            return false;
        }
        for (Action action : actionsFor(target)) {
            var verdict = Permission.judge(player, action);
            if (!verdict.allowed() && !(askIsOpen && verdict.asks())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把这一格建成目标要对世界做的事:清掉上面现有的、放上目标、清掉双格方块另一半压着的。
     * 权限层问的就是这几件——施工中逐格判与开工前整批问主人用同一份。
     */
    List<Action> actionsFor(BuildTaskRecord.Target target) {
        BlockPos pos = target.pos();
        BlockState current = peek(pos);
        List<Action> actions = new ArrayList<>(3);
        if (!current.isAir()) {
            actions.add(Action.breakBlock(pos, current));
        }
        if (!isAirTarget(target)) {
            actions.add(Action.place(pos, current, target.item()));
        }
        BlockPos other = BuildStates.otherHalfOf(pos, target.desiredState());
        if (other != null) {
            BlockState otherState = peek(other);
            if (!otherState.isAir()) {
                actions.add(Action.breakBlock(other, otherState));
            }
        }
        return actions;
    }

    /**
     * 这一格<b>注定</b>动不了吗——世界边界之外,或者砸不动的东西挡着。
     *
     * <p>和"这一刻放不下去"要分开:后者(区块没加载、她自己站在那格里、材料没到)
     * 之后就可能变,该留在待建集里;前者从一开始就不会变,留着只会白占队列里的轮次。
     */
    boolean hopeless(BuildTaskRecord.Target target) {
        BlockPos pos = target.pos();
        if (!player.level().getWorldBorder().isWithinBounds(pos)) {
            return true;
        }
        // 出了建造高度就是写不进去:setBlock 直接返回假、世界毫无变化。留在待办里的
        // 后果是每遍白扣一件料——那一格永远对不上,而扣料照扣。
        if (player.level().isOutsideBuildHeight(pos)) {
            return true;
        }
        return unbreakableAt(pos, target.desiredState());
    }

    /**
     * 这一格砸不动吗——基岩、末地传送门框架这类 {@code destroySpeed == -1} 的东西。
     *
     * <p>不判的话她会对着基岩一遍遍地清、一遍遍地失败,直到超时。<b>双格方块要连
     * 它的另一半一起查</b>:床的另一半在朝向那一格,门与高草的另一半在正上方——
     * 只查自己那一格,会出现"下半放下去了、上半卡在基岩里"的半截货。
     */
    private boolean unbreakableAt(BlockPos pos, BlockState desired) {
        var level = player.level();
        if (peek(pos).getDestroySpeed(level, pos) == -1) {
            return true;
        }
        BlockPos other = BuildStates.otherHalfOf(pos, desired);
        return other != null && peek(other).getDestroySpeed(level, other) == -1;
    }

    /** 谁都不豁免——包括同伴自己({@link #blockedBySelf}):身体占着/正落进的格子不可放置。 */
    boolean blockedByEntity(BlockPos pos, BlockState state) {
        return blockedBySelf(pos, state)
                || !player.level().isUnobstructed(player, collisionAt(pos, state));
    }

    /**
     * 挡着这一格的是她自己:{@code state} 放在这儿会和她的身体相交。没有碰撞的(火把、花)不算挡。放不放得下、排在后面、要不要先走开,
     * 问的都是这一处。
     *
     * <p>自己的身体用直接几何判交,不走实体分区索引——假人在索引里会漏检
     * (法医快照抓到过"双脚站在目标格里却放行",随后往自己身上落方块把自己
     * 封进树叶)。我在哪儿,不需要问索引。
     */
    boolean blockedBySelf(BlockPos pos, BlockState state) {
        AABB body = player.getBoundingBox();
        for (AABB piece : collisionAt(pos, state).toAabbs()) {
            if (piece.intersects(body)) {
                return true;
            }
        }
        return false;
    }

    /** {@code state} 放在 {@code pos} 时的碰撞形状,世界坐标;没有碰撞是空形状。 */
    private VoxelShape collisionAt(BlockPos pos, BlockState state) {
        return state.getCollisionShape(player.level(), pos, CollisionContext.of(player))
                .move(pos.getX(), pos.getY(), pos.getZ());
    }
}
