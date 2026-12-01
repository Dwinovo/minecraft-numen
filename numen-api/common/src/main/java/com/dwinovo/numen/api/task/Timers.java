package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.seat.ServerSeats;
import com.dwinovo.numen.api.talk.Spoken;

import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * 这个世界里全部的定时,两种:她给自己定的提醒(一次性,{@link #BY_HER})和她的主人给她定的日程(每隔一段重复,{@link #BY_OWNER},
 * 经座位由主人管)。到点都只发一件事,别的归各自的去处——提醒发一条事件,日程替主人说一句话。
 *
 * <h2>提醒属于哪条道</h2>
 * {@link TaskDispatch} 的第一条:<b>不占身体</b>。定表是当场干完的登记动作,不进任务槽、不参与替换、不上头顶气泡——
 * 身体该干嘛干嘛。所以「她在挖矿」和「她十分钟后要看炉子」可以同时成立。也<b>不能</b>走 {@link TaskPersistence}:它靠重放那次工具调用
 * 来恢复,而重放 {@code task timer … --after 60} 等于把表按回 60 秒重新计时。
 *
 * <h2>为什么用游戏刻</h2>
 * 到点时刻记的是主世界的 {@code gameTime}:世界不跑,表就不走。单机退出存档一整夜,回来时炉子里的矿也没烧,表跟着一起停才是对的。
 * 用 {@code getGameTime()} 而不是 {@code getDayTime()}——后者能被 {@code /time set} 改,一条指令就能让全部的表提前炸或者永不到期。
 * 存的是<b>绝对</b>到点刻,不是"还剩多少秒":后者是相对量,重启一次就从头开始算。
 *
 * <h2>存放</h2>
 * 世界数据库的 {@link TimerBook}。内存里这一份是工作副本:服务器开始启动时从库里一次读齐({@link #register} 接的那一步,
 * 排在开库之后、世界与同伴起来之前),之后读都走内存;每次改动换掉内存里的值,同时把同样的改动排进数据库的写车道,
 * 服务器线程不等它。写失败记一条错误日志,这次改动到下次重启就没了。没有计数器:编号是随机的十六进制,同伴名下撞了就重抽。
 *
 * <h2>到点之后</h2>
 * 每秒扫一遍({@link #tick})。她的提醒:她的身体在世界里就发一句 {@link NumenEvents#emit},事件进她的收件箱,她死着则停牌不开 run、
 * 复活时一起走;她已不在名册上就丢掉;只是休眠、没加载就留着等她回来,晚响不会响错。主人的日程:她的座位上有人坐才响——响的时候
 * 在服务端把"主人说了这句话"存进她的队列,下次到点从此刻起算;没人坐时到点的留在过去,有人坐之后的第一次扫描响一次,
 * 错过几个间隔都合成一次。
 *
 * <p>线程:读写都由 {@code this} 守着,任何线程;到点的回调在锁外。
 */
public final class Timers {

    /** 每只同伴最多挂几个提醒。表会自己响,攒着的意义有限,留个数防跑飞。 */
    public static final int MAX_PER_COMPANION = 8;
    /** 最短 1 秒。 */
    public static final int MIN_SECONDS = 1;
    /** 最长一个 MC 日(现实 20 分钟)。熔炼、酿造、等天亮都在这个尺度内。 */
    public static final int MAX_SECONDS = 1200;

    /** {@code set_by} 一列里:她自己定的。 */
    public static final String BY_HER = "her";
    /** {@code set_by} 一列里:她的主人定的。 */
    public static final String BY_OWNER = "owner";

    /** 一秒扫一次。表的精度是秒级,没必要每刻遍历。 */
    private static final long SWEEP_INTERVAL_TICKS = 20L;
    /** 提醒的编号:{@code tm} 加六位十六进制。 */
    private static final String REMINDER_PREFIX = "tm";
    private static final int REMINDER_DIGITS = 6;
    /** 日程的编号:八位十六进制。 */
    private static final int SCHEDULE_DIGITS = 8;

    /** 到点的事交给谁办:产品里是服务端主线程上的 {@link #tick} 接的那一份,单测给自己的。 */
    public interface Hands {

        /**
         * 她的提醒到点了:她的身体在世界里就发出去。
         *
         * @return 这个提醒用完了(发了,或她已不在名册上)要摘掉;还得等她回来是 {@code false}
         */
        boolean remind(UUID companion, TimerBook.Timer reminder);

        /** 她的座位上有人坐。 */
        boolean seated(UUID companion);

        /** 日程到点了,替主人说这一句。 */
        void say(UUID companion, Schedule schedule);
    }

    private record Loaded(MinecraftServer server, Timers timers) {
    }

    /** 这台服务器的定时;服务器停止时丢掉。 */
    private static volatile Loaded current;

    private final Database database;
    /** 同伴 → 编号 → 定时,两种都在里面;由 {@code this} 守着。 */
    private final Map<UUID, Map<String, TimerBook.Timer>> timers = new HashMap<>();
    private long nextSweepGameTime = Long.MIN_VALUE;

    private Timers(Database database) {
        this.database = database;
    }

    /** 模组初始化时调一次,必须排在 {@link WorldDatabase#register} 之后:读库那一步要在开库那一步之后跑。 */
    public static void register() {
        ServerLifecycle.onStarting(server -> current = new Loaded(server, load(WorldDatabase.of(server))));
        ServerLifecycle.onStopped(() -> current = null);
    }

    /**
     * 整张账读进内存并等它读完(这是启动,等得起)。早于世界加载,所以任何读定时的地方都在它之后。读不通抛出,服务器起不来,原因保留。
     */
    public static Timers load(Database database) {
        List<TimerBook.Owned> all;
        try {
            all = database.read(TimerBook::all).join();
        } catch (CompletionException e) {
            throw new IllegalStateException("Cannot load the timers from the world database", e.getCause());
        }
        Timers loaded = new Timers(database);
        for (TimerBook.Owned owned : all) {
            loaded.timers.computeIfAbsent(UUID.fromString(owned.companion()), c -> new LinkedHashMap<>())
                    .put(owned.timer().id(), owned.timer());
        }
        return loaded;
    }

    public static Timers of(MinecraftServer server) {
        Loaded loaded = current;
        if (loaded == null || loaded.server() != server) {
            throw new IllegalStateException("The timers are not loaded for this server");
        }
        return loaded.timers();
    }

    /** 这只同伴被遣散了:她的定时在内存里不再留(库里由 {@code Forgetting} 一起清)。 */
    public static void dismissed(MinecraftServer server, UUID companion) {
        of(server).forget(companion);
    }

    /** 她的定时在内存里不再留。 */
    public synchronized void forget(UUID companion) {
        timers.remove(companion);
    }

    // ---- 她的提醒:定 / 查 / 撤 ----

    /** 把请求的秒数夹进合法区间。工具据此告诉模型「你要 X,按 Y 定的」。 */
    public static int clampSeconds(int requested) {
        return Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, requested));
    }

    /**
     * 定一个提醒。{@code seconds} 应当已经过 {@link #clampSeconds}。
     *
     * @return 定好的提醒;已经挂满 {@value #MAX_PER_COMPANION} 个则返回 null
     */
    public synchronized TimerBook.Timer set(UUID companion, long nowGameTime, int seconds, String reason) {
        if (list(companion).size() >= MAX_PER_COMPANION) {
            return null;
        }
        TimerBook.Timer reminder = new TimerBook.Timer(freshId(companion, REMINDER_PREFIX, REMINDER_DIGITS),
                nowGameTime + seconds * 20L, OptionalLong.empty(), reason, BY_HER);
        keep(companion, reminder);
        return reminder;
    }

    /** 这只同伴挂着的提醒,按到点先后排。 */
    public synchronized List<TimerBook.Timer> list(UUID companion) {
        return setBy(companion, BY_HER);
    }

    /** 撤一个提醒。只认她自己定的:别的同伴的、主人定的日程的编号撤不动。 */
    public synchronized boolean cancel(UUID companion, String id) {
        TimerBook.Timer found = timers.getOrDefault(companion, Map.of()).get(id);
        if (found == null || !BY_HER.equals(found.setBy())) {
            return false;
        }
        drop(companion, id);
        return true;
    }

    /** 还剩几秒(向上取整);已经到点为 0。 */
    public static long remainingSeconds(TimerBook.Timer timer, long nowGameTime) {
        return (Math.max(0L, timer.due() - nowGameTime) + 19L) / 20L;
    }

    // ---- 主人的日程:增删改 ----

    /** 这只同伴的日程,按到点先后排。 */
    public synchronized List<Schedule> schedules(UUID companion) {
        return setBy(companion, BY_OWNER).stream().map(Timers::schedule).toList();
    }

    /**
     * 新增({@code id} 为 {@code null})或修改一条日程。每次存都从 {@code now} 起重新计时。
     *
     * @throws IllegalArgumentException 话是空的或太长、间隔越界、条数满了、要改的号不存在;原因给主人看
     */
    public synchronized Schedule putSchedule(UUID companion, String id, String words, long every, long now) {
        String said = checked(words, every);
        List<TimerBook.Timer> mine = setBy(companion, BY_OWNER);
        String made;
        if (id == null) {
            if (mine.size() >= Schedule.MAX) {
                throw new IllegalArgumentException("at most " + Schedule.MAX + " schedules per companion");
            }
            made = freshId(companion, "", SCHEDULE_DIGITS);
        } else {
            if (mine.stream().noneMatch(t -> t.id().equals(id))) {
                throw new IllegalArgumentException("no such schedule");
            }
            made = id;
        }
        TimerBook.Timer stored = new TimerBook.Timer(made, now + every, OptionalLong.of(every), said, BY_OWNER);
        keep(companion, stored);
        return schedule(stored);
    }

    /** 删一条日程;没有这一条(或那个号是她自己的提醒)返回 {@code false}。 */
    public synchronized boolean deleteSchedule(UUID companion, String id) {
        TimerBook.Timer found = timers.getOrDefault(companion, Map.of()).get(id);
        if (found == null || !BY_OWNER.equals(found.setBy())) {
            return false;
        }
        drop(companion, id);
        return true;
    }

    /**
     * 主人电脑上旧文件里的日程交上来(号与下次到点刻照旧):服务端还没有主人给她定的日程才收,有了一条也不收(那些是后来定的,
     * 旧的不该盖上去)。过不了校验的项丢掉并说清楚。
     *
     * @return 收下几条
     */
    public synchronized int handOver(UUID companion, List<Schedule> old) {
        if (!setBy(companion, BY_OWNER).isEmpty()) {
            return 0;
        }
        int taken = 0;
        for (Schedule schedule : old) {
            try {
                if (taken >= Schedule.MAX) {
                    throw new IllegalArgumentException("at most " + Schedule.MAX + " schedules per companion");
                }
                String said = checked(schedule.words(), schedule.every());
                keep(companion, new TimerBook.Timer(schedule.id(), schedule.due(), OptionalLong.of(schedule.every()), said, BY_OWNER));
                taken++;
            } catch (IllegalArgumentException refused) {
                Constants.LOG.warn("[numen-task] an old schedule of {} is not taken over: {}", companion, refused.getMessage());
            }
        }
        return taken;
    }

    /** 一句话与一个间隔够不够格:够格返回去掉首尾空白的话。 */
    private static String checked(String words, long every) {
        String said = words == null ? "" : words.strip();
        if (said.isEmpty()) {
            throw new IllegalArgumentException("a schedule needs words to say");
        }
        if (said.length() > Schedule.MAX_TEXT) {
            throw new IllegalArgumentException("a schedule's words are at most " + Schedule.MAX_TEXT + " characters");
        }
        if (every < Schedule.MIN_EVERY_TICKS || every > Schedule.MAX_EVERY_TICKS) {
            throw new IllegalArgumentException("a schedule repeats every " + Schedule.MIN_EVERY_TICKS + " to "
                    + Schedule.MAX_EVERY_TICKS + " ticks");
        }
        return said;
    }

    private static Schedule schedule(TimerBook.Timer timer) {
        return new Schedule(timer.id(), timer.words(), timer.every().getAsLong(), timer.due());
    }

    // ---- 到点 ----

    /** 排程机器每刻调一次;内部按 {@value #SWEEP_INTERVAL_TICKS} 刻降频。 */
    public static void tick(MinecraftServer server) {
        of(server).sweep(server.overworld().getGameTime(), new ServerHands(server));
    }

    /** 扫一遍:到点的提醒与日程按各自的规矩办。 */
    void sweep(long now, Hands hands) {
        List<TimerBook.Owned> due;
        synchronized (this) {
            if (nextSweepGameTime != Long.MIN_VALUE && now < nextSweepGameTime) {
                return;
            }
            nextSweepGameTime = now + SWEEP_INTERVAL_TICKS;
            due = dueAt(now);
        }
        int up = 0;
        for (TimerBook.Owned owned : due) {
            UUID companion = UUID.fromString(owned.companion());
            TimerBook.Timer timer = owned.timer();
            if (timer.every().isPresent()) {
                Schedule fired = hands.seated(companion) ? advance(companion, timer.id(), now) : null;
                if (fired != null) {
                    hands.say(companion, fired);
                }
            } else if (hands.remind(companion, timer)) {
                synchronized (this) {
                    drop(companion, timer.id());
                }
                up++;
            }
        }
        if (up > 0) {
            Constants.LOG.info("[numen-task] {} timer(s) up", up);
        }
    }

    /** 到点的,按到点先后排(到点相同的按编号)。 */
    private List<TimerBook.Owned> dueAt(long now) {
        List<TimerBook.Owned> due = new ArrayList<>();
        timers.forEach((companion, mine) -> mine.values().stream().filter(t -> t.due() <= now)
                .forEach(t -> due.add(new TimerBook.Owned(companion.toString(), t))));
        due.sort(Comparator.comparingLong((TimerBook.Owned o) -> o.timer().due()).thenComparing(o -> o.timer().id()));
        return due;
    }

    /**
     * 这条日程这次响了:下次从此刻起算,错过几个间隔都不补。返回响的这条;它这时已被删了、或改过而不再到点,是 {@code null}。
     */
    private synchronized Schedule advance(UUID companion, String id, long now) {
        TimerBook.Timer found = timers.getOrDefault(companion, Map.of()).get(id);
        if (found == null || found.every().isEmpty() || found.due() > now) {
            return null;
        }
        keep(companion, new TimerBook.Timer(id, now + found.every().getAsLong(), found.every(), found.words(), BY_OWNER));
        return schedule(found);
    }

    // ---- 内存与库 ----

    private List<TimerBook.Timer> setBy(UUID companion, String by) {
        return timers.getOrDefault(companion, Map.of()).values().stream().filter(t -> by.equals(t.setBy()))
                .sorted(Comparator.comparingLong(TimerBook.Timer::due).thenComparing(TimerBook.Timer::id)).toList();
    }

    /** 这只同伴名下没人用的编号:撞了就重抽。 */
    private String freshId(UUID companion, String prefix, int digits) {
        Map<String, TimerBook.Timer> mine = timers.getOrDefault(companion, Map.of());
        String id;
        do {
            id = prefix + String.format("%0" + digits + "x", ThreadLocalRandom.current().nextLong(1L << (4 * digits)));
        } while (mine.containsKey(id));
        return id;
    }

    /** 放进(或整条换掉)一个定时:换掉内存里的值,把同一份排进写车道。 */
    private void keep(UUID companion, TimerBook.Timer timer) {
        timers.computeIfAbsent(companion, c -> new LinkedHashMap<>()).put(timer.id(), timer);
        WorldDatabase.keep(database, "saving the timer " + timer.id() + " of companion " + companion,
                tx -> TimerBook.put(tx, companion.toString(), timer));
    }

    private void drop(UUID companion, String id) {
        Map<String, TimerBook.Timer> mine = timers.get(companion);
        if (mine != null && mine.remove(id) != null) {
            WorldDatabase.keep(database, "removing the timer " + id + " of companion " + companion,
                    tx -> TimerBook.remove(tx, companion.toString(), id));
        }
    }

    /** 服务端主线程上办到点的事。 */
    private record ServerHands(MinecraftServer server) implements Hands {

        @Override
        public boolean remind(UUID companion, TimerBook.Timer reminder) {
            NumenPlayer body = NumenPlayer.findByUuid(server, companion);
            if (body == null) {
                // 身体这会儿不在世界里。她要是已经被遣散,表跟着消失;只是休眠/没加载,就留着等她回来
                return CompanionRegistry.get(server).find(companion) == null;
            }
            NumenEvents.emit(body, EventTypes.TIMER, Map.of("id", reminder.id()),
                    "The timer you set is up: " + reminder.words()
                            + ". A timer only reminds you; it does not mean the thing is done — look at how things stand now before you decide what to do.",
                    true);
            return true;
        }

        @Override
        public boolean seated(UUID companion) {
            return ServerSeats.occupied(companion);
        }

        /** 主人说话的那个口子({@link ServerSeats#hear})把"主人说了这句话"存进她的队列,开标签上带来源,面板据此标"定时"。 */
        @Override
        public void say(UUID companion, Schedule schedule) {
            UUID owner = CompanionRegistry.get(server).find(companion).owner();
            String who = EntityLabel.shown(owner, NumenPlayer.playerName(server, owner));
            ServerSeats.hear(companion, EventQueue.saidOnSchedule(schedule.words(), ServerSeats.dayTime(), who,
                    System.currentTimeMillis()), Spoken.panel(owner));
        }
    }
}
