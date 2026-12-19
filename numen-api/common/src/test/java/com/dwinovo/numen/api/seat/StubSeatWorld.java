package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.program.ProgramRunner;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.records.PeopleBook;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.api.records.RosterBook;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.social.Social;
import com.dwinovo.numen.api.task.Timers;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 单测用的服务端世界:主线程就是调用方,程序停在测试手里,创建者与目录版本由测试定。 */
final class StubSeatWorld implements SeatWorld {

    /** 谁创建了谁:不在表里的同伴不存在。 */
    final Map<UUID, UUID> creators = new ConcurrentHashMap<>();
    final AtomicReference<String> catalogVersion = new AtomicReference<>("v1");
    volatile String state = "<runtime_state>idle</runtime_state>";
    volatile BodyTask task;
    volatile long gameTime = 100;
    /** 同伴在名册上的名字;人的名字不在这里,在"见过的人"那本账里({@link #know})。 */
    final Map<UUID, String> names = new ConcurrentHashMap<>();
    final Programs programs = new Programs();
    private final Path dir;
    private final Engine engine;
    private Database database;
    private Timers timers;

    /** 对话记录落在真库里:发出去的那个引擎(SQLite)。 */
    StubSeatWorld() {
        this(Engine.SQLITE);
    }

    StubSeatWorld(Engine engine) {
        this.engine = engine;
        try {
            dir = Files.createTempDirectory("numen-world-db");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        open();
    }

    private void open() {
        try {
            database = Database.open(engine.backend(dir), List.of(StreamBook.schema(tx -> { }), QueueBook.SCHEMA, MemoryBook.SCHEMA, TimerBook.schema(tx -> { }), Social.SCHEMA, PeopleBook.SCHEMA,
                    RosterBook.schema(tx -> { }), PermissionBook.schema(tx -> { })),
                    Executors.newVirtualThreadPerTaskExecutor()).get(10, TimeUnit.SECONDS);
            timers = Timers.load(database);
        } catch (Exception e) {
            throw new IllegalStateException("cannot open the test database", e);
        }
    }

    /** 服务器重启:库关掉、在同一个文件上再开;座位表是新的那一份由用例自己建。 */
    void restart() {
        close();
        open();
    }

    /** 关库。 */
    void close() {
        try {
            database.close().get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("cannot close the test database", e);
        }
    }

    /** 她当前的会话与里面全部的行(读排在已交的写之后);还没有会话是 null。 */
    UUID conversation(UUID companion) {
        return read(reads -> HerRecord.current(reads, companion).orElse(null));
    }

    /** 当前会话里全部的行,物理顺序。 */
    List<JsonObject> rows(UUID companion) {
        return read(reads -> StreamBook.current(reads, companion.toString())
                .map(session -> HerRecord.bodies(HerRecord.drain(reads, session, 1))).orElse(List.of()));
    }

    /** 某个会话里全部的行,物理顺序。 */
    List<JsonObject> rowsOf(UUID session) {
        return read(reads -> HerRecord.bodies(HerRecord.drain(reads, session.toString(), 1)));
    }

    <T> T read(java.util.function.Function<com.dwinovo.numen.api.db.Reads, T> work) {
        try {
            return database.read(work).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 经座位起的程序:停在这里,测试决定什么时候给结局。 */
    static final class Programs implements ProgramRunner {
        final Map<String, Consumer<Program.Outcome>> running = new ConcurrentHashMap<>();
        final Map<String, Modules> modules = new ConcurrentHashMap<>();
        final List<String> runs = new CopyOnWriteArrayList<>();
        final Map<String, String> descriptions = new ConcurrentHashMap<>();
        final List<String> cuts = new CopyOnWriteArrayList<>();
        final List<UUID> bodyStops = new CopyOnWriteArrayList<>();
        /** 被切断时给的结局;不设就只记下、程序照跑。 */
        volatile Program.Outcome onCut;
        /** 设了就不受理,以这句话为由当场结束;不设就受理。 */
        volatile String refusal;

        @Override
        public void run(UUID companion, String programId, String code, String description, Modules with,
                        Runnable accepted, Consumer<Program.Outcome> done) {
            runs.add(programId + ": " + code);
            descriptions.put(programId, description);
            modules.put(programId, with);
            if (refusal != null) {
                done.accept(Program.Outcome.refused(refusal));
                return;
            }
            running.put(programId, done);
            accepted.run();
        }

        /** 这段程序起跑时能用的模块。 */
        Modules modulesOf(String programId) {
            return modules.get(programId);
        }

        @Override
        public void cutOff(UUID companion, String programId, boolean stopBody) {
            cuts.add(programId + ": " + stopBody);
            if (onCut != null) {
                Consumer<Program.Outcome> done = running.remove(programId);
                if (done != null) {
                    done.accept(onCut);
                }
            }
        }

        @Override
        public void stopBody(UUID companion) {
            bodyStops.add(companion);
        }

        /** 程序跑完了。 */
        void finish(String programId, Program.Outcome outcome) {
            running.remove(programId).accept(outcome);
        }
    }

    StubSeatWorld createdBy(UUID companion, UUID player) {
        creators.put(companion, player);
        return this;
    }

    @Override
    public Executor main() {
        return Runnable::run;
    }

    @Override
    public boolean mayOpen(UUID player, UUID companion) {
        return player.equals(creators.get(companion));
    }

    @Override
    public SeatState state(UUID companion) {
        return new SeatState(state, task, gameTime, 6000);
    }

    @Override
    public long gameTime() {
        return gameTime;
    }

    @Override
    public long dayTime() {
        return 6000;
    }

    @Override
    public ProgramRunner programs() {
        return programs;
    }

    @Override
    public boolean owns(UUID companion, UUID person) {
        return person.equals(creators.get(companion));
    }

    @Override
    public JsonObject catalog(UUID companion) {
        JsonObject catalog = new JsonObject();
        catalog.addProperty("version", catalogVersion.get());
        catalog.add("namespaces", new com.google.gson.JsonArray());
        catalog.add("instincts", new com.google.gson.JsonArray());
        return catalog;
    }

    /** 这个人被服务器见过了,叫这个名字(他登入时服务端写的那一行)。 */
    void know(UUID person, String name) {
        try {
            database.write(tx -> {
                PeopleBook.put(tx, person.toString(), name, 1);
                return null;
            }).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 名册:创建者就是主人,同伴的名字照 {@link #names},人的名字只取 {@code people}。 */
    @Override
    public com.dwinovo.numen.api.contact.Roster roster(Map<UUID, String> people) {
        Map<UUID, String> all = new java.util.HashMap<>(people);
        names.forEach((id, name) -> {
            if (creators.containsKey(id)) {
                all.put(id, name);
            }
        });
        return new com.dwinovo.numen.api.contact.Roster(creators, all);
    }

    /** 来过的场景请求,按先后。 */
    final List<SceneRequest> sceneRequests = new CopyOnWriteArrayList<>();
    /** 场景请求的答复:没有真世界,测试说它答什么。 */
    volatile SceneReply sceneReply = new SceneReply.Refused("the stub world has no scene");

    @Override
    public SceneReply scene(UUID companion, SceneRequest request) {
        sceneRequests.add(request);
        return sceneReply;
    }

    @Override
    public Timers timers() {
        return timers;
    }

    @Override
    public Database database() {
        return database;
    }
}
