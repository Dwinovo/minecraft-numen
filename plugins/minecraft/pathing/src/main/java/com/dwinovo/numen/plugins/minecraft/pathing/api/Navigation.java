package com.dwinovo.numen.plugins.minecraft.pathing.api;

import java.util.LinkedHashMap;
import java.util.Map;

import com.dwinovo.numen.plugins.minecraft.pathing.drive.Blockage;
import com.dwinovo.numen.plugins.minecraft.pathing.drive.EditLedger;
import com.dwinovo.numen.plugins.minecraft.pathing.drive.Halt;
import com.dwinovo.numen.plugins.minecraft.pathing.drive.Journal;
import com.dwinovo.numen.plugins.minecraft.pathing.drive.PathLog;
import com.dwinovo.numen.plugins.minecraft.pathing.drive.Voyage;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goal;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Pending;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Searches;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * 一次在走的导航。宿主每个服务端刻调一次 {@link #tick}(在世界所在的线程上),直到它不再是 {@code RUNNING};
 * 半路不要了就 {@link #stop}。到了、收场、被叫停,都交出实际账({@link Report})。
 *
 * <p>段状态机说"搜索没交出路"时,为什么没路在工作线程上诊断(见 {@link Diagnosis}),这几刻身体站着不动,
 * 状态仍是 {@code RUNNING}。
 */
public final class Navigation {

    private final Voyage driver;
    private final ServerPlayer entity;
    private final Trace trace;
    private final String who;
    /** 出发时的游戏刻与墙钟:结局里对比用了几刻、几秒,看得出刻速。 */
    private final long startTick;
    private final long startNanos;
    private Pending<Outcome> diagnosis;
    private NavStatus status = NavStatus.RUNNING;
    /** 收场那一刻的游戏刻;没收场为 -1。 */
    private long endTick = -1;

    Navigation(Voyage driver, ServerPlayer entity, Trace trace) {
        this.driver = driver;
        this.entity = entity;
        this.trace = trace;
        this.who = PathLog.who(entity);
        this.startTick = entity.level().getGameTime();
        this.startNanos = System.nanoTime();
    }

    public NavStatus tick() {
        if (!status.running()) {
            return status;
        }
        advance();
        if (!status.running()) {
            endTick = entity.level().getGameTime();
        }
        return status;
    }

    private void advance() {
        if (diagnosis != null) {
            Outcome outcome = diagnosis.poll();
            if (outcome != null) {
                long spent = diagnosis.ranNanos();
                diagnosis = null;
                status = NavStatus.failed(outcome);
                log("outcome", " diagnosis " + PathLog.ms(spent));
            }
            return;
        }
        switch (driver.tick()) {
            case RUNNING -> {
            }
            case ARRIVED -> {
                status = NavStatus.ARRIVED;
                log("outcome", "");
            }
            case HALTED -> conclude(driver.halt());
        }
    }

    private void conclude(Halt halt) {
        if (halt instanceof Halt.Searched searched) {
            PathLog.info("{} the search gave no walkable route (stop {}); diagnosing why on the same snapshot", who, searched.stop());
            diagnosis = Searches.submit(cancelled -> Diagnosis.of(searched.stop(), searched.breathless(), searched.search(),
                    searched.blocking(), cancelled));
            return;
        } else if (halt instanceof Halt.Blocked blocked) {
            status = NavStatus.failed(new Outcome.Blocked(blocked.blockage()));
        } else if (halt instanceof Halt.Denied denied) {
            status = NavStatus.failed(new Outcome.Denied(denied.cell(), denied.reason()));
        } else if (halt instanceof Halt.Grounded grounded) {
            status = NavStatus.failed(new Outcome.Grounded(grounded.lack()));
        } else if (halt instanceof Halt.Stranded stranded) {
            status = NavStatus.failed(
                    new Outcome.Stranded(stranded.cell(), stranded.block()));
        }
        log("outcome", "");
    }

    /**
     * 记一行收场:结局、走了几步、实际改了几格、身体动作几个、按原因分的重规划次数、用了几刻与几秒墙钟、此刻的刻速、身体在哪。刻数与墙钟对不上
     * (刻速调高了、服务器跟不上)一眼看得出。
     */
    private void log(String event, String extra) {
        EditLedger ledger = driver.ledger();
        int dug = 0;
        int placed = 0;
        int toggled = 0;
        for (EditLedger.Entry e : ledger.entries()) {
            if (e instanceof EditLedger.Dug d) {
                dug++;
            } else if (e instanceof EditLedger.Placed p) {
                placed++;
            } else if (e instanceof EditLedger.Toggled t) {
                toggled++;
            }
        }
        PathLog.info("{} {} {} walked {} steps dug {} placed {} doors {} body actions {} replans {} took {} ticks wall {} tps {}{} {}", who, event,
                status.running() ? driver : describe(status.outcome()), ledger.steps(), dug, placed, toggled,
                driver.actions().size(), PathLog.replans(driver.journal()), ticks(),
                PathLog.seconds(System.nanoTime() - startNanos), PathLog.num(entity.level().tickRateManager().tickrate()),
                extra, PathLog.body(entity));
        trace();
    }

    /**
     * 收场的一条轨迹,与上面那行日志同源。收场只在这里报:全流程里唯一既拿得到 {@link Outcome}、又拿得到整趟行程账
     * ({@link Journal})的就是门面,段状态机那一侧只有"搜不出来了",说不出诊断成了哪一类。
     */
    private void trace() {
        Outcome outcome = status.outcome();
        Blockage cause = null;
        if (outcome instanceof Outcome.Blocked blocked) {
            cause = blocked.blockage();
        } else if (outcome instanceof Outcome.NoRoute noRoute) {
            cause = noRoute.cause();
        } else if (outcome instanceof Outcome.OutOfBudget budget) {
            cause = budget.cause();
        }
        Map<String, Integer> replans = new LinkedHashMap<>();
        driver.journal().replans().forEach((why, n) -> replans.put(why.name(), n));
        trace.path(new Trace.PathEvent(
                // 被叫停时状态还是 RUNNING(叫停的人在这一行之后才改它),没有结局
                status.running() ? "Stopped" : status.outcome().getClass().getSimpleName(),
                entity.position(),
                cause == null ? null : cause.cell(),
                cause == null || cause.reason() == null ? null : cause.reason().name(),
                ticks(), driver.ledger().steps(), replans));
    }

    /** 日志里的结局:几种带格子与方块的写齐坐标与方块 id,其余照它自己的样子。 */
    static String describe(Outcome outcome) {
        if (outcome instanceof Outcome.Blocked b) {
            return "Blocked " + PathLog.blockage(b.blockage());
        } else if (outcome instanceof Outcome.Denied d) {
            return "Denied " + PathLog.pos(d.cell()) + " " + d.reason();
        } else if (outcome instanceof Outcome.Stranded s) {
            return "Stranded " + PathLog.pos(s.cell()) + " " + PathLog.block(s.block());
        } else {
            return outcome.toString();
        }
    }

    /** 叫停:在飞的搜索作废,松开所有键(包括潜行),交出实际账。 */
    public Report stop() {
        if (diagnosis != null) {
            diagnosis.cancel();
            diagnosis = null;
        }
        if (status.running()) {
            log("halted", "");
            status = NavStatus.STOPPED;
            endTick = entity.level().getGameTime();
        }
        driver.stop();
        return report();
    }

    /** 出发以来的游戏刻数;收场了就是到收场那一刻为止。 */
    private int ticks() {
        long now = endTick >= 0 ? endTick : entity.level().getGameTime();
        return (int) (now - startTick);
    }

    /** 到此刻为止的行程报告。 */
    public Report report() {
        return new Report(status, ticks(), driver.journal(), driver.ledger(), driver.actions(), driver.dives());
    }

    /** 这一趟里最近一次"离目标最近处被拒"的那一步;没有为 null。 */
    public com.dwinovo.numen.plugins.minecraft.pathing.drive.Blockage nearestRefusal() {
        return driver.nearestRefusal();
    }

    /** 在推进:宿主的脱困反射读它。 */
    public boolean progressing() {
        return driver.progressing();
    }

    /**
     * 身体此刻站着等搜索的结论(没有路可走而搜索还没回来,或在诊断为什么没路),不在走。等的是搜索线程的真实时间,
     * 宿主据此不把这几刻算成干活。
     */
    public boolean waiting() {
        return status.running() && (diagnosis != null || driver.waiting());
    }

    /** 还没走完的那几步,按先后;排障画路线用。 */
    public java.util.List<com.dwinovo.numen.plugins.minecraft.pathing.search.Route.Leg> remaining() {
        return driver.remaining();
    }

    /** 身体此刻是计划内的坠落:宿主的摔落反射只接管计划外的。 */
    public boolean plannedFall() {
        return driver.plannedFall();
    }

    /** 身体此刻在计划内的一段水下(规划时算过,此刻的氧气也撑得到这一段走完):宿主的换气本能只接管计划外的。 */
    public boolean plannedDive() {
        return status.running() && diagnosis == null && driver.plannedDive();
    }

    /** 排障用:段状态机此刻的样子;走过的经过见日志。 */
    @Override
    public String toString() {
        return "Navigation[" + status + " " + driver + "]";
    }

    /**
     * 换目标:跟着的东西挪了,宿主把新目标交进来。在走的路终点在新目标里还算数就照走,否则从身体脚下按新目标重搜。
     * 挪多远才值得换由宿主定(跟随的迟滞在宿主那边)。只对还在走的导航起作用;到了或收场之后要去新的地方,另开一次导航。
     */
    public void retarget(Goal goal) {
        if (status.running() && diagnosis == null) {
            driver.retarget(goal);
        }
    }
}
