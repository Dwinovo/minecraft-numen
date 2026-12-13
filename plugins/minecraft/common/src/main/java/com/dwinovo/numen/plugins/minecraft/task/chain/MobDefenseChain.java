package com.dwinovo.numen.plugins.minecraft.task.chain;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.ReflexAccount;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.combat.Danger;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.combat.Fleeing;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 敌对生物逼上来时身体自己应对的那一条本能:触发 + 一场应对 + 按主人的设置({@link HostileResponse})选的应对方式。
 *
 * <h2>触发</h2>
 * 只有一个判据({@link Danger}):追她的、权限层许她动手的,而且已经进了自己的击打距离,或者就是刚打了她的那一只。
 * 设置是「不动」时本能不跑,她挨打由 {@code companion_hurt} 叫醒模型。
 *
 * <h2>一场应对</h2>
 * 从第一个危险出现,到应对做完(追她的都倒下了或再没有她够得着的、躲避时都甩开了)而且危险离开又过了 {@link #CALM_GRACE_TICKS} 刻,
 * 或者她死了;整场只收一份账。应对还在跑就不收:一群怪先后走上来是同一场,不按"这一刻谁进了击打距离"切成几场。应对方式:
 * <ul>
 *   <li><b>还手</b>:一场无差别的 {@link AttackCompanionTask},和模型派的 {@code attack} 是同一段代码,挥击、走位、退避都在那里;</li>
 *   <li><b>躲避</b>:{@link Fleeing},跑到追她的都在 {@code Menace.FLEE_DISTANCE} 格外;退不掉就改成就地还手。</li>
 * </ul>
 * 应对在场上还有危险时没了(打完一轮、追兵走远)就重开一个,所以够不着的远处射手她会一直试着去打,直到它倒下或追不上。
 *
 * <h2>为什么是反射链,而不是直接换掉她手上的活</h2>
 * 反射链是<b>抢占 + 归还</b>:她挖着矿被打断,打完矿照样接着挖({@code stop(PREEMPTED)} 明确
 * 不动逻辑字段)。若改成顶掉当前任务槽,挖矿就真没了——持久化存的是那次工具调用而不是进度。
 */
public final class MobDefenseChain implements Task, Reflex {

    /** 本能名册里的 id。 */
    public static final String ID = "mob_defense";

    /**
     * 应对做完、危险也离开后还盯这么久才算真的没事。
     *
     * <p>没有它,一只跟她跑得几乎一样快的怪会在边界上一进一出,每进出一次就重开一场应对。
     */
    private static final long CALM_GRACE_TICKS = 40;

    /** 长到等同于没有截止时间;终点由"没有危险了"说了算。 */
    private static final long NO_DEADLINE = 20L * 60L * 60L * 24L;

    /** 一场应对的两种方式。 */
    private enum Mode { FIGHT, FLEE }

    /** 一场应对的账:方式、开始与最后一次还有事(有危险,或应对还在跑)的游戏时间、当前的应对、整场见过的追兵。 */
    private static final class Episode {
        Mode mode;
        final long began;
        long engagedAt;
        Task response;
        /** 整场见过的追兵,按实体 id:收场时看哪些是她打倒的。 */
        final Map<Integer, Mob> seen = new LinkedHashMap<>();

        Episode(Mode mode, long now) {
            this.mode = mode;
            this.began = now;
            this.engagedAt = now;
        }
    }

    private Episode episode;
    /** 这一游戏刻的扫描:触发与应对同一刻问多次,只扫一次。 */
    private long scannedAt = Long.MIN_VALUE;
    private List<Mob> after = List.of();
    private List<Mob> dangers = List.of();

    public MobDefenseChain() {
    }

    @Override
    public boolean canRun(NumenPlayer companion) {
        long now = companion.level().getGameTime();
        scan(companion, now);
        if (episode == null) {
            return HostileResponse.of(companion) != HostileResponse.NOTHING && !dangers.isEmpty();
        }
        // 应对还在跑就不收:她走位、跑开的过程里怪常常不在击打距离内,不再是"危险",却还在追;打完没有、甩开没有由应对自己说
        if (!dangers.isEmpty() || episode.response != null) {
            episode.engagedAt = now;
        }
        if (now - episode.engagedAt >= CALM_GRACE_TICKS) {
            end(companion);
            return false;
        }
        return true;
    }

    @Override
    public TaskState tick(NumenPlayer companion) {
        long now = companion.level().getGameTime();
        scan(companion, now);
        if (episode == null) {
            episode = new Episode(HostileResponse.of(companion) == HostileResponse.FLEE ? Mode.FLEE : Mode.FIGHT, now);
            Constants.LOG.info("[numen-defense] {} — {} hostile(s) after her",
                    episode.mode, after.size());
        }
        after.forEach(mob -> episode.seen.putIfAbsent(mob.getId(), mob));
        // 应对没了而场上还有危险就开一个新的,开了当刻就跑一刻:这一刻挨的打要由它认领(见 dealingWith)
        if (episode.response == null && !dangers.isEmpty()) {
            episode.response = begin(companion, episode.mode, now);
        }
        if (episode.response != null) {
            TaskState state = episode.response.tick(companion);
            if (state != TaskState.RUNNING) {
                if (episode.mode == Mode.FLEE && state == TaskState.FAILED) {
                    episode.mode = Mode.FIGHT;   // 退不掉:背水一战
                }
                episode.response.result(state);   // 收场清理(导航、手势)在回执里做
                episode.response = null;
                companion.controls().releaseAll();
            }
        }
        return TaskState.RUNNING;
    }

    /** 开一个应对。还手是<b>无差别</b>的:身边的危险不是模型点名的,而且会分裂的怪一裂开,点名就作废了。 */
    private static Task begin(NumenPlayer companion, Mode mode, long now) {
        if (mode == Mode.FLEE) {
            return new Fleeing();
        }
        AttackCompanionTask fight = new AttackCompanionTask(companion,
                new AttackTaskRecord(ID, "reflex-" + now, now + NO_DEADLINE, List.of(), true));
        fight.start(companion);
        return fight;
    }

    private void scan(NumenPlayer companion, long now) {
        if (scannedAt == now) {
            return;
        }
        scannedAt = now;
        after = Danger.after(companion, Danger.RADIUS);
        dangers = Danger.dangersAmong(companion, after);
    }

    /** 收场:撤掉应对、放开按键、记账,下一次触发开新的一场。 */
    private void end(NumenPlayer companion) {
        Episode done = episode;
        BodyHold held = holdOf(done);
        episode = null;
        if (done.response != null) {
            done.response.result(TaskState.CANCELLED);
        }
        companion.controls().releaseAll();
        account(companion, done, held);
    }

    /** 整场只收一份账:按方式和结局挑那句话,主人读语言键、模型读英文。 */
    private static void account(NumenPlayer companion, Episode done, BodyHold held) {
        boolean flee = done.mode == Mode.FLEE;
        String how = flee ? "ran from" : "fought";
        String icon = flee ? "right" : "sword";
        if (companion.isDeadOrDying()) {
            String killer = companion.killedBy();
            ReflexAccount.finished(companion, held, icon,
                    Activity.of(flee ? "numen_minecraft.reflex.flee_died" : "numen_minecraft.reflex.fight_died", killer),
                    "Your body " + how + " hostile mobs on its own and you were killed by " + killer + ".");
            return;
        }
        long hp = Math.round(companion.getHealth());
        long max = Math.round(companion.getMaxHealth());
        // 算在她头上的只有原版把击杀记给她的那些:别人打死的、自己摔死烧死的不算
        List<Mob> down = done.seen.values().stream()
                .filter(mob -> mob.isDeadOrDying() && mob.getKillCredit() == companion).toList();
        if (flee) {
            ReflexAccount.finished(companion, held, icon, Activity.of("numen_minecraft.reflex.fled", hp, max),
                    "Your body ran from hostile mobs on its own and got away.");
        } else if (down.isEmpty()) {
            ReflexAccount.finished(companion, held, icon, Activity.of("numen_minecraft.reflex.fight_over", hp, max),
                    "Your body fought hostile mobs on its own until they stopped coming at you; it killed none.");
        } else {
            ReflexAccount.finished(companion, held, icon,
                    Activity.of("numen_minecraft.reflex.fight_won", kinds(down), hp, max),
                    "Your body fought hostile mobs on its own and killed: "
                            + String.join(", ", down.stream().map(EntityLabel::shown).toList()) + ".");
        }
        Constants.LOG.info("[numen-defense] done after {} ticks, {} down",
                companion.level().getGameTime() - done.began, down.size());
    }

    /** 她打倒的按种类数:{@code minecraft:zombie 3, minecraft:skeleton 1}。 */
    private static String kinds(List<Mob> mobs) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Mob mob : mobs) {
            counts.merge(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(), 1, Integer::sum);
        }
        return counts.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", "));
    }

    private BodyHold holdOf(Episode e) {
        return e.mode == Mode.FLEE
                ? new BodyHold(ID, "Your body is running away from hostile mobs on its own.",
                        Activity.of("numen_minecraft.activity.fleeing"), e.began)
                : new BodyHold(ID, "Your body is fighting hostile mobs on its own.",
                        Activity.of("numen_minecraft.activity.fighting"), e.began);
    }

    @Override
    public BodyHold hold(NumenPlayer companion) {
        return episode == null ? null : holdOf(episode);
    }

    @Override
    public boolean dealingWith(NumenPlayer companion, Entity attacker) {
        return episode != null && episode.response != null && episode.response.dealingWith(companion, attacker);
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        if (why == StopReason.BODY_GONE) {
            if (episode != null) {
                end(companion);   // 她死了:这一场就此收账,账里写被谁击杀
            }
            return;
        }
        if (episode != null && episode.response != null) {
            // 被更急的链抢走(摔落、换气):应对的状态一个不动,回来接着来。
            episode.response.stop(companion, why);
        }
    }

    @Override
    public String name() {
        return ID;
    }

    // ---- Reflex roster paperwork (constitution §6) ----

    @Override
    public String id() {
        return name();
    }

    @Override
    public String describe() {
        return "when hostile mobs come at you, your body answers on its own the way the owner set it (fight back, do nothing, or run) "
                + "and reports afterwards";
    }
}
