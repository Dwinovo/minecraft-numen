package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.mind.Mind;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gametest.GameBrain;
import com.dwinovo.numen.api.owner.Presence;
import com.dwinovo.numen.api.owner.Replies;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Set;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.programCall;
import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.spawnAt;
import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.succeedWhen;

/**
 * 服务端与主人客户端上她的大脑({@link com.dwinovo.numen.api.mind.LoopHost})之间的整条路:座位、握手、程序在服务端跑、回执回到模型,
 * 以及召唤。大脑里的事(日志、札记、日程、对话、库)在大脑那一头的单测里,这里只测要世界在场才有意义的。模型是脚本化的({@link Scripted}),
 * 其余全是产品里的部件。
 */
public class BrainGameTests {

    // 每个批次都自己定下世界(难度、时刻、天气、模拟距离、权限设置),不继承上一批留下的:批次的先后说不准
    @BeforeBatch(batch = "numen_brain")
    public static void prepareBrainBatch(ServerLevel level) {
        GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON);
    }

    /** 按事先排好的回复答的"模型";记下每次收到的请求。 */
    static final class Scripted implements Mind {
        final Deque<ModelOutcome> replies = new ArrayDeque<>();
        final List<ModelRequest> asked = new ArrayList<>();

        Scripted say(String text) {
            replies.add(new ModelOutcome.Answered(new AssistantTurn(text, List.of(), null), Usage.ZERO));
            return this;
        }

        Scripted call(String tool, String arguments) {
            replies.add(new ModelOutcome.Answered(new AssistantTurn("", List.of(new com.dwinovo.numen.api.agent.provider.LlmToolCall(
                    "call-" + replies.size(), tool, arguments)), null), Usage.ZERO));
            return this;
        }

        Scripted program(String code) {
            replies.add(new ModelOutcome.Answered(new AssistantTurn("", List.of(programCall(code)), null), Usage.ZERO));
            return this;
        }

        @Override
        public Cause unavailable(com.dwinovo.numen.api.library.EntryId provider) {
            return null;
        }

        @Override
        public LlmEndpoint endpoint(com.dwinovo.numen.api.library.EntryId provider) {
            return LlmEndpoint.unresolved("");
        }

        @Override
        public void ask(com.dwinovo.numen.api.library.EntryId provider, UUID companion, ModelRequest request, CancelToken cancel,
                        Consumer<ModelPort.Delta> onDelta, Consumer<ModelOutcome> onDone) {
            asked.add(request);
            onDone.accept(replies.poll());
        }
    }

    /** 主人的话 → 模型派一段程序 → 程序经座位在服务端跑 → 回执回到模型 → 最终回复,整条回路都落进她的日志;大脑是主人客户端上的那一份。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void owner_words_run_the_whole_loop_through_the_seat(GameTestHelper helper) {
        Scripted mind = new Scripted().program("return 1 + 1").say("算好了:2");
        NumenPlayer her = spawnAt(helper, "gametest_thinker", new BlockPos(3, 2, 3), false);
        GameBrain brain = GameBrain.sit(helper.getLevel().getServer(), her, mind);
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                brain.host().submitPrompt("算一下 1 + 1");
                spoken[0] = true;
            }
            Checks.assertTrue(helper, mind.asked.size() == 2, "the model was asked " + mind.asked.size() + " time(s)");
            List<ConvoState.Msg> t = brain.recorded().stream()
                    .filter(m -> !(m instanceof ConvoState.Msg.User u && u.content().startsWith("<events>") && !u.content().contains("<query"))).toList();
            Checks.assertTrue(helper, t.size() == 4 && t.get(0) instanceof ConvoState.Msg.User
                            && t.get(1) instanceof ConvoState.Msg.Assistant a && a.turn().hasToolCalls()
                            && t.get(2) instanceof ConvoState.Msg.Tool && t.get(3) instanceof ConvoState.Msg.Assistant,
                    "the record does not hold user, call, receipt, reply: " + t);
            ConvoState.Msg.Tool receipt = (ConvoState.Msg.Tool) t.get(2);
            Checks.assertTrue(helper, receipt.content().contains("2"), "the receipt does not carry the program's value: "
                    + receipt.content());
            Checks.assertTrue(helper, mind.asked.get(1).messages().stream().anyMatch(m -> m instanceof ConvoState.Msg.Tool),
                    "the second request did not carry the receipt");
            Checks.assertTrue(helper, mind.asked.get(0).messages().stream().anyMatch(m -> m instanceof ConvoState.Msg.User u
                            && u.content().startsWith("<runtime_state>")
                            && u.content().contains("<you>" + com.dwinovo.numen.api.sdk.EntityLabel.shown(her) + "</you>")),
                    "the request did not carry the state the server gave at the start of the run, with who she is");
            brain.close();
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        });
    }

    /**
     * 主人带图说一句:图先经座位存进她的会话,再随主人行进记录与下一次请求;图编号对得上,收件箱里那一句也带着它。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void a_picture_the_owner_sends_reaches_her_record_through_the_seat(GameTestHelper helper) {
        Scripted mind = new Scripted().say("看见了");
        NumenPlayer her = spawnAt(helper, "gametest_seer", new BlockPos(3, 2, 3), false);
        GameBrain brain = GameBrain.sit(helper.getLevel().getServer(), her, mind);
        List<CompletableFuture<List<String>>> sent = new ArrayList<>();

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (sent.isEmpty()) {
                sent.add(brain.host().submitPrompt("看这个", List.of(picturePng(8))));
            }
            CompletableFuture<List<String>> upload = sent.get(0);
            Checks.assertTrue(helper, upload.isDone(), "the seat did not take the picture");
            List<String> ids = upload.join();
            Checks.assertTrue(helper, ids.size() == 1, "the picture got " + ids.size() + " id(s)");
            ConvoState.Msg.User said = brain.recorded().stream()
                    .filter(m -> m instanceof ConvoState.Msg.User u && !u.pictures().isEmpty())
                    .map(ConvoState.Msg.User.class::cast).findFirst().orElse(null);
            Checks.assertTrue(helper, said != null, "her record does not hold the owner's picture");
            Checks.assertTrue(helper, said.pictures().size() == 1 && said.pictures().get(0).id().equals(ids.get(0)),
                    "the record's picture id does not match the one the seat gave: " + said.pictures());
            Checks.assertTrue(helper, said.content().contains("看这个"), "the record lost the words: " + said.content());
            Checks.assertTrue(helper, !mind.asked.isEmpty() && mind.asked.get(0).messages().stream()
                            .anyMatch(m -> m instanceof ConvoState.Msg.User u && !u.pictures().isEmpty()),
                    "the model's request did not carry the picture");
            brain.close();
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        });
    }

    /** 一张真能解码的方图,图上一点随机的颜色。 */
    private static Picture picturePng(int side) {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(side, side,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                image.setRGB(x, y, 0xFF3A7BD5);
            }
        }
        image.setRGB(0, 0, 0xFF000000 | (int) System.nanoTime());
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            javax.imageio.ImageIO.write(image, "png", out);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new Picture("image/png", out.toByteArray());
    }

    /**
     * 一只同伴用 {@code SendMessage} 给另一只(同一位主人的,经联系人这一扇门结成联系人)发消息:收的那一只被叫醒,她的记录里主人行带着服务端展开的
     * {@code <chat>} 块,她在那段聊天里读到的位置随这一行在同一个事务里往前走。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_brain")
    public static void a_message_one_companion_sends_wakes_the_other_and_lands_in_her_record_with_her_read_position_moved(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        UUID owner = UUID.randomUUID();
        NumenPlayer sender = com.dwinovo.numen.api.gametest.Bodies.spawn(server, UUID.randomUUID(), "gametest_sender", owner,
                helper.getLevel(), new net.minecraft.world.phys.Vec3(helper.absolutePos(new BlockPos(3, 2, 3)).getX() + 0.5,
                        helper.absolutePos(new BlockPos(3, 2, 3)).getY(), helper.absolutePos(new BlockPos(3, 2, 3)).getZ() + 0.5));
        NumenPlayer receiver = com.dwinovo.numen.api.gametest.Bodies.spawn(server, UUID.randomUUID(), "gametest_receiver", owner,
                helper.getLevel(), new net.minecraft.world.phys.Vec3(helper.absolutePos(new BlockPos(5, 2, 5)).getX() + 0.5,
                        helper.absolutePos(new BlockPos(5, 2, 5)).getY(), helper.absolutePos(new BlockPos(5, 2, 5)).getZ() + 0.5));
        String receiverId = "player@" + com.dwinovo.numen.api.sdk.EntityLabel.code(receiver.getUUID());
        Scripted senderMind = new Scripted().call("SendMessage", "{\"to\":\"" + receiverId + "\",\"message\":\"the iron is east\"}").say("sent");
        Scripted receiverMind = new Scripted().say("got it");
        GameBrain sending = GameBrain.sit(server, sender, senderMind);
        GameBrain receiving = GameBrain.sit(server, receiver, receiverMind);
        var database = com.dwinovo.numen.api.database.WorldDatabase.of(server);
        int[] stage = {0};
        java.util.concurrent.CompletableFuture<?>[] setup = new java.util.concurrent.CompletableFuture<?>[1];
        java.util.concurrent.CompletableFuture<Long>[] read = new java.util.concurrent.CompletableFuture[1];

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, sending.ready() && receiving.ready(), "the two brains have not taken their seats");
            if (stage[0] == 0) {
                var roster = com.dwinovo.numen.api.seat.ServerSeats.roster();
                setup[0] = com.dwinovo.numen.api.contact.Contacts.request(database, roster, notice -> { }, owner.toString(),
                                new com.dwinovo.numen.api.social.Action.MakeContacts(
                                        com.dwinovo.numen.api.social.Party.companion(sender.getUUID().toString()),
                                        com.dwinovo.numen.api.social.Party.companion(receiver.getUUID().toString())))
                        .thenCompose(request -> com.dwinovo.numen.api.contact.Contacts.accept(database, roster, notice -> { },
                                request.orElseThrow().id(), owner.toString()));
                stage[0] = 1;
            }
            Checks.assertTrue(helper, setup[0].isDone(), "the contacts are not made yet");
            setup[0].join();
            if (stage[0] == 1) {
                sending.host().submitPrompt("tell her where the iron is");
                stage[0] = 2;
            }
            Checks.assertTrue(helper, receiverMind.asked.size() >= 1, "the other companion was not woken");
            String told = receiverMind.asked.get(0).messages().stream().map(Object::toString)
                    .collect(java.util.stream.Collectors.joining("\n"));
            Checks.assertTrue(helper, told.contains("<chat id=\"player@" + com.dwinovo.numen.api.sdk.EntityLabel.code(sender.getUUID())
                            + "\" name=\"gametest_sender\">") && told.contains("the iron is east"),
                    "the request did not carry the chat block: " + told);
            Checks.assertTrue(helper, receiving.recorded().stream().anyMatch(m -> m instanceof ConvoState.Msg.User u
                            && u.content().contains("<chat id=") && u.content().contains("the iron is east")),
                    "her record's user row does not hold the chat block: " + receiving.recorded());
            if (read[0] == null) {
                read[0] = database.read(reads -> com.dwinovo.numen.api.social.Chats.summaries(reads,
                        com.dwinovo.numen.api.social.Party.companion(receiver.getUUID().toString())).stream()
                        .flatMap(summary -> summary.members().stream())
                        .filter(member -> member.party().equals(com.dwinovo.numen.api.social.Party.companion(receiver.getUUID().toString())))
                        .mapToLong(com.dwinovo.numen.api.social.Member::readSeq).max().orElse(-1));
            }
            Checks.assertTrue(helper, read[0].isDone(), "the read position has not been read");
            Checks.assertTrue(helper, read[0].join() == 1, "her read position did not move: " + read[0].join());
            sending.close();
            receiving.close();
            CompanionFactory.despawn(server, sender);
            CompanionFactory.despawn(server, receiver);
        });
    }

    /**
     * 主人经自己客户端的人的请求建群、带她进群、对她点名说一句:她的大脑被叫醒,她的记录里主人行带着 {@code <chat>} 块,说话的人对她而言是 {@code your owner}。
     * 请求走的是产品里的同一条连接与同一批处理({@code chats/send} 等),不经联系人那一扇门直接调。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_brain")
    public static void an_owner_who_makes_a_group_and_brings_her_wakes_her_by_addressing_her_over_the_wire(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        UUID owner = UUID.randomUUID();
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.spawn(server, UUID.randomUUID(), "gametest_grouped", owner,
                helper.getLevel(), new net.minecraft.world.phys.Vec3(helper.absolutePos(new BlockPos(3, 2, 3)).getX() + 0.5,
                        helper.absolutePos(new BlockPos(3, 2, 3)).getY(), helper.absolutePos(new BlockPos(3, 2, 3)).getZ() + 0.5));
        Scripted mind = new Scripted().say("on my way");
        GameBrain brain = GameBrain.sit(server, her, mind);
        String[] chat = new String[1];
        java.util.concurrent.CompletableFuture<?>[] setup = new java.util.concurrent.CompletableFuture<?>[1];

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (setup[0] == null) {
                var client = brain.client();
                setup[0] = client.ask(com.dwinovo.numen.api.seat.SeatMethods.GROUPS_CREATE, wire("name", "Mining crew"))
                        .thenCompose(created -> {
                            chat[0] = created.get("chat").getAsString();
                            return client.ask(com.dwinovo.numen.api.seat.SeatMethods.GROUPS_BRING,
                                    wire("chat", chat[0], "companion", her.getUUID().toString()));
                        })
                        .thenCompose(brought -> {
                            com.google.gson.JsonObject mentioned = wire("kind", "companion", "id", her.getUUID().toString());
                            com.google.gson.JsonArray mentions = new com.google.gson.JsonArray();
                            mentions.add(mentioned);
                            com.google.gson.JsonObject params = wire("chat", chat[0], "text", "come to the mine");
                            params.add("mentions", mentions);
                            return client.ask(com.dwinovo.numen.api.seat.SeatMethods.CHATS_SEND, params);
                        });
            }
            Checks.assertTrue(helper, setup[0].isDone(), "the group is not made, or she not brought, or the message not sent yet");
            setup[0].join();
            Checks.assertTrue(helper, mind.asked.size() >= 1, "she was not woken by being addressed");
            String block = "<chat id=\"" + com.dwinovo.numen.api.contact.Roster.groupId(chat[0]) + "\"";
            Checks.assertTrue(helper, brain.recorded().stream().anyMatch(m -> m instanceof ConvoState.Msg.User u && u.content().contains(block)
                            && u.content().contains(", your owner] come to the mine")),
                    "her record's user row does not hold the chat block with her owner as the speaker: " + brain.recorded());
            brain.close();
            CompanionFactory.despawn(server, her);
        });
    }

    private static com.google.gson.JsonObject wire(String... pairs) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            o.addProperty(pairs[i], pairs[i + 1]);
        }
        return o;
    }

    /**
     * 没有人坐着她的座位时来的事存在服务端她的队列里,下一个坐上去的大脑(换了一台电脑也一样)一开座位就拿到:断线重连不丢事。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void what_was_queued_while_nobody_sat_is_there_when_a_brain_sits_again(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        NumenPlayer her = spawnAt(helper, "gametest_waiting", new BlockPos(3, 2, 3), false);
        GameBrain[] brain = {GameBrain.sit(server, her, new Scripted())};
        boolean[] away = {false};

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain[0].ready(), "her brain has not taken the seat");
            if (!away[0]) {
                brain[0].close();
                com.dwinovo.numen.api.seat.ServerSeats.tell(her.getUUID(), com.dwinovo.numen.api.agent.inbox.EventTypes.TALK,
                        "<event kind=\"talk\">[阿岚] 你好</event>");
                brain[0] = GameBrain.sit(server, her, new Scripted());
                away[0] = true;
            }
            Checks.assertTrue(helper, brain[0].ready(), "her second brain has not taken the seat");
            Checks.assertTrue(helper, brain[0].host().inbox().entries().stream().anyMatch(e -> e.text().contains("你好")),
                    "what came while nobody sat is not in her queue: " + brain[0].host().inbox().entries());
            brain[0].close();
            CompanionFactory.despawn(server, her);
        });
    }

    /** 她写下的记忆在世界数据库里,下一个坐上她座位的大脑一开座位就有索引、要正文时向服务端取。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void what_she_remembers_is_in_the_database_for_the_next_brain(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        NumenPlayer her = spawnAt(helper, "gametest_remembering", new BlockPos(3, 2, 3), false);
        GameBrain[] brain = {GameBrain.sit(server, her, new Scripted())};
        int[] stage = {0};
        java.util.concurrent.CompletableFuture<?>[] stored = {null};
        java.util.concurrent.CompletableFuture<String>[] body = new java.util.concurrent.CompletableFuture[1];

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain[0].ready(), "her brain has not taken the seat");
            if (stage[0] == 0) {
                brain[0].host().notes().write("main-base", "main base -340,68,120", "world", "door faces east");
                stage[0] = 1;
            }
            if (stage[0] == 1) {
                if (stored[0] == null) {
                    stored[0] = com.dwinovo.numen.api.database.WorldDatabase.of(server).read(
                            reads -> com.dwinovo.numen.api.records.MemoryBook.count(reads, her.getUUID().toString()));
                }
                Checks.assertTrue(helper, stored[0].isDone() && (int) stored[0].join() == 1, "the memory is not in the database yet");
                brain[0].close();
                brain[0] = GameBrain.sit(server, her, new Scripted());
                stage[0] = 2;
            }
            Checks.assertTrue(helper, brain[0].ready(), "her second brain has not taken the seat");
            Checks.assertTrue(helper, brain[0].host().notes().find("main-base") != null, "the next brain's index lacks the memory");
            if (body[0] == null) {
                body[0] = brain[0].host().notes().read("main-base").thenApply(note -> note.content());
            }
            Checks.assertTrue(helper, body[0].isDone() && body[0].join().equals("door faces east"), "the body did not come from the server");
            brain[0].close();
            CompanionFactory.despawn(server, her);
        });
    }

    /**
     * 主人经座位定的日程到点时,服务端在座位上有人坐的时候把"主人说了这句话"存进她的队列,大脑收到、开一轮。日程的间隔最短 1000 刻,
     * 比用例的时限长,所以先经座位存下(存放、校验、镜像都走产品里的路),再用同一个存法把到点刻提到 40 刻之后。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_brain")
    public static void a_schedule_put_through_the_seat_speaks_to_her_while_a_brain_sits(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Scripted mind = new Scripted().say("看过了");
        NumenPlayer her = spawnAt(helper, "gametest_scheduled", new BlockPos(3, 2, 3), false);
        GameBrain brain = GameBrain.sit(server, her, mind);
        int[] stage = {0};
        java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.seat.SeatClient.SchedulePut>[] put = new java.util.concurrent.CompletableFuture[1];

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (stage[0] == 0) {
                put[0] = brain.host().putSchedule(null, "check the farm", com.dwinovo.numen.api.task.Schedule.MIN_EVERY_TICKS);
                stage[0] = 1;
            }
            Checks.assertTrue(helper, put[0].isDone() && put[0].join().stored() != null, "the seat has not answered the schedule");
            com.dwinovo.numen.api.task.Schedule stored = put[0].join().stored();
            Checks.assertTrue(helper, brain.host().schedules().equals(List.of(stored)), "the panel's list is not the server's answer");
            if (stage[0] == 1) {
                long now = server.overworld().getGameTime();
                com.dwinovo.numen.api.task.Timers.of(server).putSchedule(her.getUUID(), stored.id(), stored.words(), stored.every(),
                        now - stored.every() + 40);
                stage[0] = 2;
            }
            Checks.assertTrue(helper, mind.asked.stream().anyMatch(request -> request.messages().stream().anyMatch(m ->
                            m instanceof ConvoState.Msg.User u && u.content().contains("check the farm")
                                    && com.dwinovo.numen.api.agent.llm.QueryMarkup.scheduled(u.content()))),
                    "the schedule has not spoken to her: " + mind.asked.size() + " request(s)");
            brain.close();
            CompanionFactory.despawn(server, her);
        });
    }

    /** 轨迹文件里的一行。只给这些用例读,不做通用的读取器。 */
    record TraceRecord(com.google.gson.JsonObject json) {
        String type() {
            return json.get("type").getAsString();
        }

        long run() {
            return json.get("run").getAsLong();
        }

        int n() {
            return json.get("n").getAsInt();
        }

        String string(String key) {
            return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : null;
        }

        static List<TraceRecord> readAll(java.nio.file.Path file) throws java.io.IOException {
            List<TraceRecord> out = new ArrayList<>();
            if (!java.nio.file.Files.isRegularFile(file)) {
                return out;
            }
            for (String line : java.nio.file.Files.readAllLines(file)) {
                if (line.isBlank()) {
                    continue;
                }
                com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(line).getAsJsonObject();
                if (o.has("type") && "header".equals(o.get("type").getAsString())) {
                    continue;
                }
                out.add(new TraceRecord(o));
            }
            return out;
        }
    }

    /** 这一只轨迹里 {@code type} 那一类的记录。 */
    private static List<TraceRecord> traceRecords(GameBrain brain, String type) {
        try {
            return TraceRecord.readAll(brain.host().trace().file()).stream().filter(r -> r.type().equals(type)).toList();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 她身体这一本轨迹里 {@code type} 那一类的记录;身体的轨迹经服务端的写车道落盘,还没落下来就是空的。 */
    private static List<TraceRecord> bodyTraceRecords(NumenPlayer her, String type) {
        java.nio.file.Path file = com.dwinovo.numen.api.entity.BodyTrace.of(her).file();
        if (file == null || !java.nio.file.Files.exists(file)) {
            return List.of();
        }
        try {
            return TraceRecord.readAll(file).stream().filter(r -> r.type().equals(type)).toList();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 寻路的"为什么"落到她身体的轨迹文件里:服务端的寻路写服务端那一本,不经她的大脑。 */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = "numen_brain")
    public static void aPathThatGivesUpLandsInHerTrace(GameTestHelper helper) {
        com.dwinovo.numen.api.agent.trace.TraceRecorders.record();
        NumenPlayer her = spawnAt(helper, "gametest_stuck", new BlockPos(3, 2, 3), false);
        GameBrain brain = GameBrain.sit(helper.getLevel().getServer(), her, new Scripted());
        // 模板坐标先换成世界坐标:setBlock 收的是相对模板的,tick 里身体站在世界里
        BlockPos feet = helper.absolutePos(new BlockPos(8, 1, 8));
        // 四面与头顶围成基岩盒子:她出不去,这一趟必然收场并诊断出"没有路"
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 0; dy <= 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean shell = dx == -2 || dx == 2 || dy == 0 || dy == 3 || dz == -2 || dz == 2;
                    helper.getLevel().setBlockAndUpdate(feet.offset(dx, dy, dz),
                            shell ? net.minecraft.world.level.block.Blocks.BEDROCK.defaultBlockState()
                                    : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        }
        her.teleportTo(helper.getLevel(), feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, Set.of(), 0f, 0f, true);
        BlockPos goal = feet.offset(12, 0, 0);

        var nav = com.dwinovo.numen.plugins.minecraft.nav.CompanionPorts.navigator(her,
                        com.dwinovo.numen.plugins.minecraft.nav.CompanionPorts.dangers(her), List.of())
                .drive(com.dwinovo.numen.plugins.minecraft.pathing.api.NavRequest.to(
                        com.dwinovo.numen.plugins.minecraft.pathing.search.Goals.at(goal),
                        com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec.defaults()));

        succeedWhen(helper, () -> {
            var status = nav.tick();
            Checks.assertTrue(helper, !status.running(), "这一趟还没收场: " + status);
            List<TraceRecord> paths = bodyTraceRecords(her, "path");
            Checks.assertTrue(helper, !paths.isEmpty(), "寻路的一条都没落进她身体的轨迹,结局是 " + status);
            TraceRecord last = paths.get(paths.size() - 1);
            Checks.assertTrue(helper, !"Arrived".equals(last.string("outcome")), "围死了却说到了: " + last.json());
            Checks.assertTrue(helper, last.string("outcome") != null, "收场那条没结局: " + last.json());
            brain.close();
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        });
    }

    /** 每一轮模型请求都留一份"她当时看到了什么":发出去的那份运行期状态原文,一字不多一字不少。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void everyTurnLeavesWhatSheSawOnDisk(GameTestHelper helper) {
        com.dwinovo.numen.api.agent.trace.TraceRecorders.record();
        Scripted mind = new Scripted().say("看到了");
        NumenPlayer her = spawnAt(helper, "gametest_seer", new BlockPos(3, 2, 3), false);
        GameBrain brain = GameBrain.sit(helper.getLevel().getServer(), her, mind);
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                brain.host().submitPrompt("你周围有什么");
                spoken[0] = true;
            }
            List<TraceRecord> turns = traceRecords(brain, "turn");
            Checks.assertTrue(helper, turns.size() == 1, "one turn, got " + turns.size());
            TraceRecord turn = turns.get(0);
            Checks.assertTrue(helper, turn.n() == 1, "the first turn of the run is 1, got " + turn.n());
            Checks.assertTrue(helper, turn.run() > 0, "the turn does not carry its run");
            String sent = mind.asked.get(0).messages().stream()
                    .filter(m -> m instanceof ConvoState.Msg.User u && u.content().startsWith("<runtime_state>"))
                    .map(m -> ((ConvoState.Msg.User) m).content()).findFirst().orElse("");
            Checks.assertTrue(helper, !sent.isEmpty(), "the request did not carry a runtime_state at all");
            Checks.assertTrue(helper, sent.equals(turn.string("runtime")), "what was recorded is not what was sent");
            brain.close();
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        });
    }

    /**
     * 装着客户端的玩家进服,什么也不用调:平台的登入响应自己把开场那包(协议号)发出去,客户端才有得报到。登入响应赶不上"玩家已在玩家表里"那一刻时
     * (Fabric 的登入事件发在原版登记玩家之前),开场就发不出去,她的程序里的客户端函数、她的大脑都找不到这位主人的客户端。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void a_player_joining_with_our_client_is_opened_to_by_the_platform(GameTestHelper helper) {
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_opened");
        var sent = GameTestKit.received(owner).stream()
                .filter(p -> p instanceof com.dwinovo.numen.api.network.payload.ServerHelloPayload opener
                        && opener.protocol() == com.dwinovo.numen.api.owner.Presence.PROTOCOL)
                .toList();
        Checks.assertTrue(helper, sent.size() == 1, "the opener was not sent once when the player joined: " + sent);
        GameTestKit.leave(owner);
        helper.succeed();
    }

    /**
     * 装了客户端的主人进服:报到之前服务端只发开场那一包(协议号),名册也等着;报到之后得到回答(是不是管理员)、名册,
     * 并补上会话列表,整条路经真的发包。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void a_client_that_says_hello_is_answered_and_caught_up(GameTestHelper helper) throws Exception {
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_greeter");
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(owner.level().getServer(), owner.getUUID(), "gametest_greeted",
                helper.getLevel(), net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))));
        // 开场在平台的登入或频道登记那一刻发;再调一次不重发
        com.dwinovo.numen.api.platform.PlayerSessions.channelReady(owner);
        com.dwinovo.numen.api.entity.Companions.syncRosterToOwner(owner.level().getServer(), owner);

        var before = GameTestKit.received(owner).stream()
                .filter(p -> p.type().id().getNamespace().equals(com.dwinovo.numen.api.Constants.MOD_ID)).toList();
        Checks.assertTrue(helper, before.size() == 1
                        && before.get(0) instanceof com.dwinovo.numen.api.network.payload.ServerHelloPayload opener
                        && opener.protocol() == com.dwinovo.numen.api.owner.Presence.PROTOCOL,
                "before the hello the server sent more than its opener: " + before);

        com.dwinovo.numen.api.owner.Replies.hello(owner, com.dwinovo.numen.api.owner.Presence.PROTOCOL);

        var sent = GameTestKit.received(owner);
        Checks.assertTrue(helper, sent.stream().anyMatch(p -> p instanceof com.dwinovo.numen.api.network.payload.HelloAckPayload),
                "no hello answer for an ordinary player: " + sent);
        Checks.assertTrue(helper, sent.stream().anyMatch(p -> p instanceof com.dwinovo.numen.api.network.payload.CompanionListPayload),
                "the roster was not sent after the hello: " + sent);
        com.dwinovo.numen.api.entity.Companions.dismiss(owner.level().getServer(), owner.getUUID(), List.of(her.getUUID()));
        GameTestKit.leave(owner);
        helper.succeed();
    }

    /** 同一个人重新进服也要重新报到:旧客户端的联动不再算数,名册等新客户端报到齐了才发。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void a_returning_owner_must_check_in_again(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        var owner = GameTestKit.presentPlayerAs(helper, id, "gt_returning");
        Replies.hello(owner, Presence.PROTOCOL, Set.of("oldmod"));
        Checks.assertTrue(helper, Presence.provides(id, "oldmod"), "the first client did not check in");
        com.dwinovo.numen.api.platform.PlayerSessions.left(owner);
        GameTestKit.leave(owner);
        boolean reported = Presence.hasClient(id);
        boolean provides = Presence.provides(id, "oldmod");

        var back = GameTestKit.presentPlayerAs(helper, id, "gt_returning");
        com.dwinovo.numen.api.entity.Companions.syncRosterToOwner(back.level().getServer(), back);
        var before = GameTestKit.received(back).stream().map(p -> p.type().id())
                .filter(key -> key.getNamespace().equals(com.dwinovo.numen.api.Constants.MOD_ID)).toList();
        Checks.assertTrue(helper, before.equals(List.of(com.dwinovo.numen.api.network.payload.ServerHelloPayload.TYPE.id())),
                "before the new hello: " + before + ", after logout: hasClient=" + reported + ", provides=" + provides);
        Checks.assertTrue(helper, !reported && !provides, "the old client was still present after logout");

        Replies.hello(back, Presence.PROTOCOL, Set.of("newmod"));
        Checks.assertTrue(helper, Presence.provides(id, "newmod") && !Presence.provides(id, "oldmod"),
                "the new client should provide only its own mods");
        Checks.assertTrue(helper, GameTestKit.received(back).stream()
                        .anyMatch(p -> p instanceof com.dwinovo.numen.api.network.payload.CompanionListPayload),
                "the roster did not arrive after the new hello");
        GameTestKit.leave(back);
        helper.succeed();
    }

    /** 协议版本对不上的客户端被断开,话里说要装哪一版;回答、名册、她的东西都不发。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_brain")
    public static void a_client_of_another_protocol_is_refused_with_the_reason(GameTestHelper helper) throws Exception {
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_mismatch");
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(owner.level().getServer(), owner.getUUID(), "gametest_unserved",
                helper.getLevel(), net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))));
        GameTestKit.received(owner);

        com.dwinovo.numen.api.owner.Replies.hello(owner, com.dwinovo.numen.api.owner.Presence.PROTOCOL + 1);
        com.dwinovo.numen.api.entity.Companions.syncRosterToOwner(owner.level().getServer(), owner);

        var refusals = GameTestKit.disconnects(owner);
        Checks.assertTrue(helper, refusals.size() == 1
                        && refusals.get(0).getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents said
                        && said.getKey().equals(com.dwinovo.numen.api.data.ModLanguageData.Keys.CLIENT_REQUIRED),
                "a client of another protocol was not refused with the reason: " + refusals);
        var sent = GameTestKit.received(owner);
        Checks.assertTrue(helper, sent.isEmpty(), "a refused client was sent something: " + sent);
        com.dwinovo.numen.api.entity.Companions.dismiss(owner.level().getServer(), owner.getUUID(), List.of(her.getUUID()));
        GameTestKit.leave(owner);
        helper.succeed();
    }

    /**
     * 召唤只要名字,不设前提:什么都没选的召唤,服务端只造出身体、登记进名册,她的创建者是主人;大脑与库绑定在主人的客户端上,不在这里。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_brain")
    public static void summoning_takes_only_a_name(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_summoner");

        com.dwinovo.numen.api.network.payload.SummonRequestPayload.handle(
                new com.dwinovo.numen.api.network.payload.SummonRequestPayload("gametest_born",
                        com.dwinovo.numen.api.entity.SummonSetup.NONE), owner);

        var born = server.getPlayerList().getPlayerByName("gametest_born");
        Checks.assertTrue(helper, born instanceof NumenPlayer, "the companion was not summoned");
        Checks.assertTrue(helper, CompanionRegistry.get(server).find(born.getUUID()) != null
                        && CompanionRegistry.get(server).find(born.getUUID()).owner().equals(owner.getUUID()),
                "she is not on the roster as her owner's");
        Checks.assertTrue(helper, !born.isCreative(), "she arrived in creative without being asked");

        com.dwinovo.numen.api.entity.Companions.dismiss(server, owner.getUUID(), List.of(born.getUUID()));
        GameTestKit.leave(owner);
        helper.succeed();
    }

    /** 召唤卡上选的模式随召唤请求一起来:她到达时已经落下,和事后在编辑卡上改走的是同一条路。主人在创造,创造的门是开的。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_brain")
    public static void a_summon_request_with_a_setup_has_her_in_that_mode_as_she_arrives(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_setup_owner");
        owner.setGameMode(net.minecraft.world.level.GameType.CREATIVE);

        com.dwinovo.numen.api.network.payload.SummonRequestPayload.handle(
                new com.dwinovo.numen.api.network.payload.SummonRequestPayload("gametest_setup",
                        new com.dwinovo.numen.api.entity.SummonSetup(true)), owner);

        var born = server.getPlayerList().getPlayerByName("gametest_setup");
        Checks.assertTrue(helper, born instanceof NumenPlayer, "the companion was not summoned");
        Checks.assertTrue(helper, born.isCreative(), "she did not arrive in the mode picked on the card");

        com.dwinovo.numen.api.entity.Companions.dismiss(server, owner.getUUID(), List.of(born.getUUID()));
        GameTestKit.leave(owner);
        helper.succeed();
    }

    /** 座位给她的状态里写着主人游戏里选的语言:客户端报给服务端的那个值。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_brain")
    public static void her_state_names_the_language_her_owners_game_is_set_to(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var owner = GameTestKit.presentPlayer(helper, null, "gametest_zh_owner", "zh_cn");
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "gametest_lang",
                helper.getLevel(), net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))));
        com.dwinovo.numen.api.gametest.GameBrain brain = com.dwinovo.numen.api.gametest.GameBrain.sit(server, her,
                new Scripted());
        java.util.concurrent.CompletableFuture<?>[] asked = new java.util.concurrent.CompletableFuture<?>[1];
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (asked[0] == null) {
                asked[0] = brain.state();
            }
            Checks.assertTrue(helper, asked[0].isDone(), "the seat has not answered the state request");
            String state = ((com.dwinovo.numen.api.seat.SeatClient.Sitting) asked[0].join()).state().text();
            Checks.assertTrue(helper, state.contains("<owner language=\"Chinese (China)\"/>"),
                    "her state does not name the language of her owner's game: " + state);
            brain.close();
            com.dwinovo.numen.api.entity.Companions.dismiss(server, owner.getUUID(), List.of(her.getUUID()));
            GameTestKit.leave(owner);
        });
    }
}
