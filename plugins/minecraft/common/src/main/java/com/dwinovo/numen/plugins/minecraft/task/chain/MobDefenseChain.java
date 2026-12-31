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
import com.dwinovo.numen.plugins.minecraft.combat.Loadout;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.combat.Fleeing;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * 应对在场上还有可应对的危险时没了(打完一轮、追兵走远)就重开一个;若追兵被判为既走不到也射不到({@link UnreachableFoes}),
 * 本能将其暂时压制并在没有其它可应对危险时立刻收场放手,把身体交回给模型,待冷却到期、位置明显变化或拿到可用远程武器后再试。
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
    static final long CALM_GRACE_TICKS = 40;

    /** 长到等同于没有截止时间;终点由"没有危险了"说了算。 */
    private static final long NO_DEADLINE = 20L * 60L * 60L * 24L;

    /** 一场应对的两种方式。 */
    enum Mode { FIGHT, FLEE }

    /** 这一刻扫到的一只追兵:实体 id、此刻位置与原版引用(仅实机结账时读击杀归属,单测可为 null)。 */
    record SeenMob(int id, Vec3 pos, Mob live) {}

    /** 这一刻的扫描结果:追她的,以及其中此刻是危险的。 */
    record Scan(List<SeenMob> after, List<SeenMob> dangers) {}

    /** 接入游戏世界与应对任务的窄口:实机走 {@link #LIVE},单测注入假世界与假反击任务。 */
    interface Port {
        long gameTime(NumenPlayer companion);
        HostileResponse setting(NumenPlayer companion);
        Vec3 selfPos(NumenPlayer companion);
        boolean hasRanged(NumenPlayer companion);
        Scan scan(NumenPlayer companion);
        Task startFlee(NumenPlayer companion);
        Task startFight(NumenPlayer companion, AttackTaskRecord record);
        Vec3 livePos(NumenPlayer companion, int id);
        void releaseControls(NumenPlayer companion);
        void account(NumenPlayer companion, Mode mode, long began, Collection<Mob> seen, BodyHold held);
    }

    private static final Port LIVE = new Port() {
        @Override
        public long gameTime(NumenPlayer companion) {
            return companion.level().getGameTime();
        }

        @Override
        public HostileResponse setting(NumenPlayer companion) {
            return HostileResponse.of(companion);
        }

        @Override
        public Vec3 selfPos(NumenPlayer companion) {
            return companion.position();
        }

        @Override
        public boolean hasRanged(NumenPlayer companion) {
            return Loadout.forTarget(companion, companion).hasRanged();
        }

        @Override
        public Scan scan(NumenPlayer companion) {
            List<Mob> afterMobs = Danger.after(companion, Danger.RADIUS);
            List<Mob> dangerMobs = Danger.dangersAmong(companion, afterMobs);
            return new Scan(toSeen(afterMobs), toSeen(dangerMobs));
        }

        @Override
        public Task startFlee(NumenPlayer companion) {
            return new Fleeing();
        }

        @Override
        public Task startFight(NumenPlayer companion, AttackTaskRecord record) {
            AttackCompanionTask fight = new AttackCompanionTask(companion, record);
            fight.start(companion);
            return fight;
        }

        @Override
        public Vec3 livePos(NumenPlayer companion, int id) {
            Entity entity = companion.level().getEntity(id);
            return entity != null && entity.isAlive() ? entity.position() : null;
        }

        @Override
        public void releaseControls(NumenPlayer companion) {
            companion.controls().releaseAll();
        }

        @Override
        public void account(NumenPlayer companion, Mode mode, long began, Collection<Mob> seen, BodyHold held) {
            MobDefenseChain.account(companion, mode, began, seen, held);
        }
    };

    private static List<SeenMob> toSeen(List<Mob> mobs) {
        return mobs.stream().map(mob -> new SeenMob(mob.getId(), mob.position(), mob)).toList();
    }

    /** 一场应对的账:方式、开始与最后一次还有事(有可应对的危险,或应对还在跑)的游戏时间、当前的应对、整场见过的追兵。 */
    private static final class Episode {
        Mode mode;
        final long began;
        long engagedAt;
        Task response;
        /** 当前还手任务持有的账本(仅 {@link Mode#FIGHT} 时非空):收场时读它新判出的不可达目标。 */
        AttackTaskRecord fightRecord;
        /** 开这场还手时已预先填入账本的不可达 id:收场时不把它们当成新判出的重复刷新冷却。 */
        Set<Integer> preSeeded = Set.of();
        /** 整场见过的追兵,按实体 id:收场时看哪些是她打倒的。 */
        final Map<Integer, Mob> seen = new LinkedHashMap<>();

        Episode(Mode mode, long now) {
            this.mode = mode;
            this.began = now;
            this.engagedAt = now;
        }
    }

    private final Port port;
    /** 跨场保留的不可达目标压制表:一场因不可达收场后,下一刻不能立刻对同一只重启寻路。 */
    private final UnreachableFoes unreachable = new UnreachableFoes();
    private Episode episode;
    /** 这一游戏刻的扫描:触发与应对同一刻问多次,只扫一次。 */
    private long scannedAt = Long.MIN_VALUE;
    private List<SeenMob> after = List.of();
    private List<SeenMob> dangers = List.of();

    public MobDefenseChain() {
        this(LIVE);
    }

    MobDefenseChain(Port port) {
        this.port = port;
    }

    @Override
    public boolean canRun(NumenPlayer companion) {
        long now = port.gameTime(companion);
        scan(companion, now);
        if (episode == null) {
            return port.setting(companion) != HostileResponse.NOTHING && !dangers.isEmpty();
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
        long now = port.gameTime(companion);
        scan(companion, now);
        if (episode == null) {
            episode = new Episode(port.setting(companion) == HostileResponse.FLEE ? Mode.FLEE : Mode.FIGHT, now);
            Constants.LOG.info("[numen-defense] {} — {} hostile(s) after her",
                    episode.mode, after.size());
        }
        for (SeenMob mob : after) {
            if (mob.live() != null) {
                episode.seen.putIfAbsent(mob.id(), mob.live());
            }
        }
        // 应对没了而场上还有可应对的危险就开一个新的,开了当刻就跑一刻:这一刻挨的打要由它认领(见 dealingWith)
        if (episode.response == null && !dangers.isEmpty()) {
            begin(companion, episode, now);
        }
        if (episode.response != null) {
            TaskState state = episode.response.tick(companion);
            if (state != TaskState.RUNNING) {
                boolean gaveUp = finishResponse(companion, episode, state, now);
                if (gaveUp && dangers.isEmpty()) {
                    // 剩下的危险都已判为不可达:立刻收场放手,把身体交回给模型(不再干等 CALM_GRACE_TICKS)
                    end(companion);
                }
            }
        }
        return TaskState.RUNNING;
    }

    /** 开一个应对。还手是<b>无差别</b>的:身边的危险不是模型点名的,而且会分裂的怪一裂开,点名就作废了。 */
    private void begin(NumenPlayer companion, Episode ep, long now) {
        if (ep.mode == Mode.FLEE) {
            ep.fightRecord = null;
            ep.preSeeded = Set.of();
            ep.response = port.startFlee(companion);
            return;
        }
        AttackTaskRecord record = new AttackTaskRecord(ID, "reflex-" + now, now + NO_DEADLINE, List.of(), true);
        Set<Integer> suppressed = unreachable.activeIds();
        suppressed.forEach(record::unreachable);
        ep.fightRecord = record;
        ep.preSeeded = suppressed;
        ep.response = port.startFight(companion, record);
    }

    /**
     * 应对跑完一刻的收尾:清理响应、吸收新判出的不可达目标并同步扣掉本刻缓存的 {@link #dangers}。
     *
     * @return 这次应对是否新放弃了至少一只仍活着的不可达目标
     */
    private boolean finishResponse(NumenPlayer companion, Episode ep, TaskState state, long now) {
        if (ep.mode == Mode.FLEE && state == TaskState.FAILED) {
            ep.mode = Mode.FIGHT;   // 退不掉:背水一战
        }
        boolean gaveUp = recordUnreachable(companion, ep, now);
        ep.response.result(state);   // 收场清理(导航、手势)在回执里做
        ep.response = null;
        ep.fightRecord = null;
        ep.preSeeded = Set.of();
        port.releaseControls(companion);
        if (gaveUp) {
            dangers = dangers.stream()
                    .filter(mob -> !unreachable.suppressed(mob.id(), mob.pos()))
                    .toList();
        }
        return gaveUp;
    }

    private boolean recordUnreachable(NumenPlayer companion, Episode ep, long now) {
        if (ep.fightRecord == null) {
            return false;
        }
        Set<Integer> reported = ep.fightRecord.unreachable();
        if (reported.isEmpty()) {
            return false;
        }
        Vec3 selfPos = null;
        boolean hasRanged = false;
        boolean recorded = false;
        for (int id : reported) {
            if (ep.preSeeded.contains(id)) {
                continue;
            }
            Vec3 mobPos = positionOf(companion, id);
            if (mobPos == null) {
                continue;   // 这只已经死了或不在世界里,无需压制
            }
            if (!recorded) {
                selfPos = port.selfPos(companion);
                hasRanged = port.hasRanged(companion);
            }
            unreachable.mark(id, now, selfPos, mobPos, hasRanged);
            recorded = true;
        }
        return recorded;
    }

    private Vec3 positionOf(NumenPlayer companion, int id) {
        for (SeenMob mob : after) {
            if (mob.id() == id) {
                return mob.live() == null || mob.live().isAlive() ? mob.pos() : null;
            }
        }
        return port.livePos(companion, id);
    }

    private void scan(NumenPlayer companion, long now) {
        if (scannedAt == now) {
            return;
        }
        scannedAt = now;
        Scan raw = port.scan(companion);
        after = raw.after();
        if (unreachable.isEmpty()) {
            dangers = raw.dangers();
            return;
        }
        unreachable.refresh(now, port.selfPos(companion), port.hasRanged(companion));
        if (unreachable.isEmpty()) {
            dangers = raw.dangers();
            return;
        }
        for (SeenMob mob : after) {
            unreachable.suppressed(mob.id(), mob.pos());
        }
        dangers = raw.dangers().stream()
                .filter(mob -> !unreachable.suppressed(mob.id(), mob.pos()))
                .toList();
    }

    /** 收场:撤掉应对、放开按键、记账,下一次触发开新的一场。 */
    private void end(NumenPlayer companion) {
        Episode done = episode;
        BodyHold held = holdOf(done);
        episode = null;
        if (done.response != null) {
            done.response.result(TaskState.CANCELLED);
        }
        port.releaseControls(companion);
        port.account(companion, done.mode, done.began, done.seen.values(), held);
    }

    /** 整场只收一份账:按方式和结局挑那句话,主人读语言键、模型读英文。 */
    private static void account(NumenPlayer companion, Mode mode, long began, Collection<Mob> seen, BodyHold held) {
        boolean flee = mode == Mode.FLEE;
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
        List<Mob> down = seen.stream()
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
                companion.level().getGameTime() - began, down.size());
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
            unreachable.clear();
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
