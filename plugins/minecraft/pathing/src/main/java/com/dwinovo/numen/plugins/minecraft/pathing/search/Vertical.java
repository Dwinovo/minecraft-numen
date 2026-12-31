package com.dwinovo.numen.plugins.minecraft.pathing.search;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

import com.dwinovo.numen.plugins.minecraft.pathing.plan.BodySnapshot;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.CostModel;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Mobility;
import com.dwinovo.numen.plugins.minecraft.pathing.world.BodyStats;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Footing;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Kinematics;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 竖直方向的额外代价下界:从节点走到目标,脚所在的格要升或降几层,每一层至少比"按疾跑走过这一步的水平距离"多花多少刻。
 * 估价 = 水平底价({@link Goal#estimate})+ 挖开的额外代价({@link Burial})+ 这里的竖直额外代价({@link Estimate})。
 *
 * <p>怎么算:放宽问题的精确解。放宽成水平上随便走、不管站不站得住、不计挖,竖直每层各付各的,每一步付的额外代价是
 * "这一步真实代价减去疾跑走完它的水平距离"的下界,各种走法逐一核对过({@link EstimateConsistencyTest}):
 * <ul>
 *   <li><b>往上一个节点</b>:跳上去的一步(上一级)至少一个起跳间隔({@link Kinematics#jumpCycleTicks})加规格的起跳罚分,
 *       水平挪一格,水平底价已经付了一个疾跑一格,剩下的是额外代价(垫柱、攀爬、游往上更贵,都不比它低)。
 *       脚只抬半格也升一个节点的台阶、半砖不用跳,耗时只是一步走路,额外代价为零——只要快照里<b>这一层</b>出现过这样的落脚
 *       (顶面离下一格底不到迈步高度的方块:{@link Footing#tops});规格许跑酷时,跑酷落在高一级上,空中的工夫由跨过的几格水平距离
 *       付了,只剩起跳罚分;</li>
 *   <li><b>往下 {@code n} 个节点</b>:一次落脚(下一级、下落)是走出边沿再落到地上,至少付走出边沿的工夫加落下去的工夫
 *       ({@link Kinematics#fallLandingTicks})减去水平底价;规格许挖时,向下挖只付落下去的工夫。落差至少是节点数减去落脚那一层
 *       落脚高度的小数部分,最高是身体在规格愿意承受的摔伤下换算出的落差({@link CostModel#maxFallDrop});落脚那一层出现过液体、
 *       可攀爬的方块(活板门也可能接在梯子上)、落上去比石头摔得轻的方块(干草、床、黏液……),或身上带着水桶(倒水接住),落脚不受这个上限。落 {@code n} 个节点最少付多少,是把 {@code n} 拆成若干次落脚、每次付的和最小。
 *       斜走不升降节点,它的升降落差由跳与落带过。</li>
 * </ul>
 * <p>身体许飞时多一条路:飞着升或降一层,每层至少 {@code 竖直每格的耗时 − 水平疾飞每格的耗时} 刻(水平上同时挪一格的话,水平底价已经付了疾飞一格;
 * 只升降不挪的更贵)。它与上面的走法按层取便宜的,所以对哪种混着走的路线都仍是下界。
 *
 * 目标交出到了时脚所在的高度范围({@link Goal#heights()}):节点比它低就要升,比它高就要降,在范围里不用。没有范围的目标不加。
 * 表是问到哪一层才填到哪一层:快照里有这些方块的层(只扫调色板里有它们的方块段)一层一层读,没问到的层一格不读;
 * 填出来的数与一开始把整张表填满逐位相同。
 */
final class Vertical {

    /** 不加。 */
    static final Vertical NONE = new Vertical();

    private final CostModel model;
    private final BodyStats body;
    private final Levels levels;
    /** 表的下标 0 对应的层。 */
    private final int base;
    private final int top;
    private final int lo;
    private final int hi;
    /** 往上一个节点至少多付的刻数。 */
    private final double jump;
    private final double sprint;
    private final boolean bucket;
    /** 飞着升或降一层至少比水平底价多付多少;不许飞为无穷。 */
    private final double flight;
    /** 落在硬地上最高能落多少:身体与规格合起来的摔落上限。 */
    private final double fallLimit;
    /** {@code up[y - base]}:节点在第 {@code y} 层(低于 {@code lo})走到 {@code lo} 层至少多花的刻数;只填到 {@code upFrom}。 */
    private final double[] up;
    private int upFrom;
    private double upSum;
    /** {@code down[y - base]}:节点在第 {@code y} 层(高于 {@code hi})落到 {@code hi} 层至少多花的刻数;只填到 {@code downTo}。 */
    private final double[] down;
    private int downTo;
    /** {@code fresh[k]}:落脚高度没有小数部分时,一次落 {@code k} 个节点的落脚多付的刻数;还没算过为 NaN。 */
    private final double[] fresh;

    private Vertical() {
        this(null, null, null, 0, 0, 0, 0);
    }

    private Vertical(CostModel model, BodyStats body, Levels levels, int base, int top, int lo, int hi) {
        this.model = model;
        this.body = body;
        this.levels = levels;
        this.base = base;
        this.top = top;
        this.lo = lo;
        this.hi = hi;
        if (levels == null) {
            this.jump = 0;
            this.sprint = 0;
            this.bucket = false;
            this.flight = Double.POSITIVE_INFINITY;
            this.fallLimit = 0;
        } else {
            double penalty = model.spec().jumpPenalty();
            double jumping = Math.max(0, Kinematics.jumpCycleTicks(body, 1.0, body.stepHeight()) + penalty - Kinematics.sprintTicksPerBlock(body));
            this.flight = flightExtra(model);
            this.jump = Math.min(model.spec().parkour() ? Math.min(jumping, penalty) : jumping, flight);
            this.sprint = Kinematics.sprintTicksPerBlock(body);
            this.bucket = model.body().carriesWaterBucket();
            this.fallLimit = model.maxFallDrop();
        }
        this.up = new double[Math.max(0, top - base)];
        this.upFrom = Math.min(lo, top);
        this.down = new double[Math.max(0, top - base)];
        this.downTo = Math.max(hi + 1, base) - 1;
        this.fresh = new double[Math.max(0, top - base) + 1];
        Arrays.fill(fresh, Double.NaN);
    }

    /**
     * 脚在第 {@code y} 层的节点走进目标,竖直方向至少还要多付的刻数。表不是一开始就填满的:问到哪一层,才把它和它到目标之间的层读出来
     * ({@link Levels})、算到那一层;所以只能在搜索的那一个线程上用。
     */
    double floor(int y) {
        if (levels == null) {
            return 0;
        }
        return y < lo ? rise(y) : y > hi ? fall(y) : 0;
    }

    /** 这次搜索的竖直额外代价:读 {@code view} 里的方块,按 {@code model} 的身体与规格,目标交出的高度范围。 */
    static Vertical of(SearchView view, CostModel model, Goal goal) {
        Goal.Heights heights = goal.heights();
        // 升降附加价以走出边沿、落地后走回格心为前提。不能走时只保留各目标的水平下界。
        if (heights == null || !Kinematics.canWalk(model.body().stats())) {
            return NONE;
        }
        BodyStats body = model.body().stats();
        int base = view.getMinBuildHeight();
        return new Vertical(model, body, new Levels(view, model.body()), base, base + view.getHeight(), heights.lo(), heights.hi());
    }

    /** 往上:从目标那一层往下一层层累加,累加的先后与逐层填满整张表时一样。 */
    private double rise(int y) {
        if (y < base || y >= Math.min(lo, top)) {
            return 0;
        }
        while (upFrom > y) {
            upFrom--;
            upSum += levels.smoothRise(upFrom) ? 0 : jump;
            up[upFrom - base] = upSum;
        }
        return up[y - base];
    }

    /** 往下:从目标那一层往上一层层算,每一层只读比它低的层。 */
    private double fall(int y) {
        if (y < Math.max(hi + 1, base) || y >= top) {
            return 0;
        }
        while (downTo < y) {
            downTo++;
            down[downTo - base] = cheapestFall(downTo);
        }
        return down[y - base];
    }

    /** 飞着升或降一层至少比水平底价多付的刻数;不许飞为无穷。 */
    private static double flightExtra(CostModel model) {
        Mobility mobility = model.body().mobility();
        if (!mobility.mayFly()) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.max(0, Kinematics.flyClimbTicksPerBlock(mobility.flyingSpeed()) - Kinematics.flyTicksPerBlock(mobility.flyingSpeed()));
    }

    private double cheapestFall(int y) {
        // 飞着往下一层(落点在 hi 层之上还要接着往下)
        double best = y - 1 >= hi ? flight + (y - 1 > hi ? down[y - 1 - base] : 0) : Double.POSITIVE_INFINITY;
        for (int k = 1; y - k >= hi; k++) {
            int land = y - k;
            double fraction = levels.fraction(land);
            if (!bucket && !levels.bypass(land)
                    && k > Math.max(1, Math.floor(fallLimit + fraction + Footing.EPSILON))) {
                continue;
            }
            double once = fraction == 0 ? fresh(k) : landing(k, fraction);
            best = Math.min(best, once + (land > hi ? down[land - base] : 0));
        }
        return best;
    }

    private double fresh(int k) {
        if (Double.isNaN(fresh[k])) {
            fresh[k] = landing(k, 0);
        }
        return fresh[k];
    }

    /**
     * 一次落 {@code k} 个节点的落脚至少比水平底价多付多少:走出边沿加落下去的工夫减去疾跑一格。落差至少 {@code k} 减去落脚高度的
     * 小数部分 {@code fraction}。落一个节点还有向下挖(只付落下去的工夫,挖的钱在埋深里),规格许挖时取便宜的。
     */
    private double landing(int k, double fraction) {
        double landing = Kinematics.fallLandingTicks(body, k - fraction);
        double straight = Math.max(0, Kinematics.walkOffEdgeTicks(body) + landing - sprint);
        return k == 1 && model.spec().dig() ? Math.min(straight, landing) : straight;
    }

    /**
     * 快照里每一层有什么落脚:顶面的小数部分、落进去不摔的液体与可攀爬的方块。问到哪一层才读哪一层;第 {@code y} 层的落脚来自这一层的
     * 矮方块和下面一层顶面超过一格的栅栏、墙({@link Footing} 找脚下的托也只看这两层),所以问第 {@code y} 层读它和它下面那一层。
     *
     * <p>读一次要把快照里每个方块段的调色板问一遍,与读几层关系不大;所以一个区段高度(16 层)那一带里读过的层是连续的一段,
     * 再问到它外面的层时,这一段向那个方向长一倍(至少到那一层),一带最多读四五次、多读的不超过要的一倍。
     */
    private static final class Levels {
        private static final int BAND = 16;

        private final SearchView view;
        private final BodySnapshot body;
        private final int base;
        /** 节点在这一层、脚踩在矮方块上,脚在格里最高的小数部分。 */
        private final double[] fraction;
        /** 这一层有液体或可攀爬的方块。 */
        private final boolean[] bypass;
        /** 每一带读过的层是 {@code [readFrom, readTo)}(从最低的一层数起);没读过两头相等。 */
        private final int[] readFrom;
        private final int[] readTo;
        private final Map<BlockState, Info> known = new IdentityHashMap<>();

        private Levels(SearchView view, BodySnapshot body) {
            this.view = view;
            this.body = body;
            this.base = view.getMinBuildHeight();
            this.fraction = new double[view.getHeight()];
            this.bypass = new boolean[view.getHeight()];
            int bands = (view.getHeight() + BAND - 1) / BAND;
            this.readFrom = new int[bands];
            this.readTo = new int[bands];
        }

        double fraction(int y) {
            int i = y - base;
            if (i < 0 || i >= fraction.length) {
                return 0;
            }
            read(i);
            return fraction[i];
        }

        boolean bypass(int y) {
            int i = y - base;
            if (i < 0 || i >= bypass.length) {
                return false;
            }
            read(i);
            return bypass[i];
        }

        /** 从第 {@code y} 层的节点升到上一层不用跳:这一层有顶面离下一格底不到迈步高度的落脚。 */
        boolean smoothRise(int y) {
            return 1 - fraction(y) <= body.stats().stepHeight() + Footing.EPSILON;
        }

        /** 第 {@code i} 层(从最低的一层数起)的落脚都读进来了:它自己的方块,和下面一层顶面够高、伸进它的方块。 */
        private void read(int i) {
            ensure(i);
            if (i > 0) {
                ensure(i - 1);
            }
        }

        /** 第 {@code i} 层的方块读过了:没读过就把它所在一带读过的那一段向它长一倍(至少到它)。 */
        private void ensure(int i) {
            int band = i / BAND;
            int from = readFrom[band];
            int to = readTo[band];
            if (i >= from && i < to) {
                return;
            }
            int bottom = band * BAND;
            int top = Math.min(bottom + BAND, fraction.length);
            if (from == to) {
                scan(i, i + 1);
                readFrom[band] = i;
                readTo[band] = i + 1;
            } else if (i >= to) {
                int upTo = Math.min(top, Math.max(i + 1, to + (to - from)));
                scan(to, upTo);
                readTo[band] = upTo;
            } else {
                int downTo = Math.max(bottom, Math.min(i, from - (to - from)));
                scan(downTo, from);
                readFrom[band] = downTo;
            }
        }

        /** 读第 {@code [from, to)} 层(从最低的一层数起)的方块。 */
        private void scan(int from, int to) {
            view.forEachBlock(base + from, base + to, state -> known.computeIfAbsent(state, s -> Info.of(body, s)).interesting(), (state, y) -> {
                Info info = known.get(state);
                int at = y - base;
                if (info.bypass() && at >= 0 && at < bypass.length) {
                    bypass[at] = true;
                }
                for (double top : info.tops()) {
                    int reaches = y + (int) Math.floor(top + Footing.EPSILON) - base;
                    if (reaches >= 0 && reaches < fraction.length) {
                        fraction[reaches] = Math.max(fraction[reaches], top - Math.floor(top + Footing.EPSILON));
                    }
                }
            });
        }
    }

    /** 比较"落上去摔多重"用的落差:大到任何减轻摔伤的方块都与石头分得出。 */
    private static final double SOFT_PROBE = 1000;

    /**
     * 一种方块状态:碰撞箱顶面的高度、能不能落进去不摔;以及值得逐格找出来的({@code interesting}):顶面有小数(不是整格也不是空),
     * 或落进去不摔(含落上去比石头摔得轻)。调色板里每种状态每个方块段都问一遍,所以开搜时算定。
     */
    private record Info(double[] tops, boolean bypass, boolean interesting) {

        static Info of(BodySnapshot body, BlockState state) {
            // 落上去比石头摔得轻的方块(摔伤的公式只在 BodySnapshot.fallDamage 一处):落差不受硬地上限约束
            boolean softens = body.fallDamage(SOFT_PROBE, state) < body.fallDamage(SOFT_PROBE, Blocks.STONE.defaultBlockState());
            boolean bypass = !state.getFluidState().isEmpty() || state.is(BlockTags.CLIMBABLE) || state.getBlock() instanceof TrapDoorBlock
                    || softens;
            double[] tops = Footing.tops(body.stats(), state);
            boolean interesting = bypass;
            for (double top : tops) {
                interesting |= top - Math.floor(top + Footing.EPSILON) > Footing.EPSILON;
            }
            return new Info(tops, bypass, interesting);
        }
    }
}
