package com.dwinovo.numen.plugins.minecraft.nav;

import com.dwinovo.numen.plugins.minecraft.pathing.search.Goal;

import net.minecraft.core.BlockPos;

import java.util.function.Supplier;

/**
 * 贴住一副会动的带:任务持有的一块积木(不是继承来的)。每刻交给它到位带、起步带和朝哪儿,它答一句:在走、到位、走不到。
 *
 * <p>规则只有一条:手上没有在走的路、脚又在起步带里,就是到位,一趟路都不开;否则朝到位带走——没有在走的就开一趟,有就把最新的
 * 带交给它;到了就收掉这一趟、答到位;失败就答走不到,那一趟留在手上,任务读了原因再收。到没到、要不要起步都只问带
 * ({@link Feet#in}),与寻路定起点、判到达同一条规则,没有第二把尺子。
 *
 * <p>路仍是任务手上的那一个位置:积木只经 {@link Lane} 开路、换目标、走一刻、收,自己不拿着路。
 */
public final class Pursuit {

    /** 这一刻的回答。 */
    public enum Status { MOVING, IN_PLACE, FAILED }

    /** 任务手上"在走的那一趟路"的位置:积木经它开路、换目标、走一刻、收。 */
    public interface Lane {
        /** 手上有一趟在走的路。 */
        boolean walking();

        /** 朝 {@code goal} 走:没有在走的就开一趟,有就把目标换成它。 */
        void head(Goal goal, BlockPos toward);

        /** 走一刻。 */
        Trip.Status tick();

        /** 收掉在走的这一趟。 */
        void stop();
    }

    private final Supplier<Feet> feet;
    private final Lane lane;

    public Pursuit(Supplier<Feet> feet, Lane lane) {
        this.feet = feet;
        this.lane = lane;
    }

    /**
     * 每刻调一次。{@code arrive}:站在哪儿算到位;{@code resume}:到位之后出了哪儿才重新起步;{@code toward}:给人说"朝哪儿"的那一格。
     */
    public Status tick(Goal arrive, Goal resume, BlockPos toward) {
        if (inPlace(resume)) {
            return Status.IN_PLACE;
        }
        lane.head(arrive, toward);
        return switch (lane.tick()) {
            case RUNNING -> Status.MOVING;
            case ARRIVED -> {
                lane.stop();
                yield Status.IN_PLACE;
            }
            case FAILED -> Status.FAILED;
        };
    }

    /** 到位了吗:手上没有在走的路,脚又在 {@code resume} 里。脚悬空时不下到位的结论,交给寻路处理站不住的情况。 */
    public boolean inPlace(Goal resume) {
        if (lane.walking()) {
            return false;
        }
        Feet here = feet.get();
        return here != null && here.in(resume);
    }
}
