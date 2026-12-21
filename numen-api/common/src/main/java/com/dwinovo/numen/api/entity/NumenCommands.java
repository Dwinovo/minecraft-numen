package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.config.Authority;
import com.dwinovo.numen.api.config.Lacks;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.network.payload.ClientUiActionPayload;
import com.dwinovo.numen.api.network.payload.TokenOrderPayload;
import com.dwinovo.numen.mcp.server.McpToken;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.dwinovo.numen.api.network.NumenNetwork;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.world.entity.Entity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The server-side {@code /numen} command tree: the players' verbs. Her own functions are
 * not here — they are the Lua API ({@code sdk.ApiRegistry}), off the MC command tree. The verbs whose work
 * is on the caller's own computer ({@code settings}, {@code debug}, {@code token}) are parsed here and carried
 * out there: the server fires a payload back at the caller ({@link ClientUiActionPayload},
 * {@link TokenOrderPayload}).
 *
 * <pre>
 *   /numen settings                  open the settings GUI on the caller's client
 *   /numen debug                     toggle debug mode (the caller's chat UI shows text unfiltered)
 *   /numen token create &lt;brain|channel&gt; [all|&lt;companion&gt;] [&lt;days&gt;]
 *                                    issue an external brain token on the caller's computer: shown once, copied
 *                                    to the clipboard; a name with spaces or non-ASCII letters goes in quotes
 *   /numen token list                list the caller's tokens
 *   /numen token revoke &lt;id&gt;         revoke one; sessions using it are disconnected
 *   /numen drive &lt;companion&gt; &lt;program&gt; (op) run a Lua program as her, through the same entry as her own;
 *                                    a name with spaces or non-ASCII letters goes in quotes
 * </pre>
 *
 * 召唤、下线、删除、权限设置、答复征询在面板与卡片上做,不在这棵树里。
 *
 * <h2>只给玩家</h2>
 * 她作为一个玩家也在 MC 的指令树上,行首带 {@code /} 的一行就是以她的身份在这棵树上执行。{@code /numen} 这个根只给
 * 不是她的来源({@link #FOR_PLAYERS}:她的权限集里带着标记 {@link Authority#COMPANION},这一道检查把有它的挡住),一处定下,
 * 挂在它下面的每一格都随之(见 {@link #graft}):原版的补全、{@code help}、解析都按 {@code requires} 过滤,她看不见、
 * 用不了设置、令牌、drive 这些,{@code /numen …} 对她就是"服务器不让你用"。{@code /execute as 她 run numen …} 也进不来:
 * 解析时按发指令的人的权限集查 {@code requires}。
 *
 * <h2>指令树建一次</h2>
 * 原版每载入一回资源建一个 {@code Commands},它在构造里把指令树转成解析用与补全用的两份快照,之后不再读原来的树。
 * 所以 {@code /numen} 下的内容以建树那一刻为准:固定的几格,加上那一刻 {@link #PLUGGED} 里的插件指令。
 * 节点的 {@code requires} 只能是权限检查,补全只能是 {@code SuggestionProviders#serverOnly} 一类可序列化的,参数类型用
 * {@code net.minecraft.commands.arguments} 里的包装,否则建树时抛出。
 */
@com.dwinovo.numen.api.Internal
public final class NumenCommands {

    /** {@code /numen} 这个根。 */
    public static final String ROOT = "numen";
    /** 来源不是她(玩家、控制台、命令方块):这棵树只给他们。 */
    private static final PermissionProviderCheck<CommandSourceStack> FOR_PLAYERS =
            Commands.hasPermission(new Lacks(Authority.COMPANION));

    /** 谁开了"UI 文本不过滤直出"的调试模式。 */
    private static final java.util.Set<java.util.UUID> DEBUG_TEXT = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** 插件经 {@link com.dwinovo.numen.api.NumenApi#command} 挂的指令:{@code /numen} 的根每次被读都按这张表现算,指令树建的那一刻读到什么,树里就是什么。 */
    private static final List<LiteralArgumentBuilder<CommandSourceStack>> PLUGGED =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** 现行的 {@code /numen} 根(每建一棵指令树换一个);插件登记时用它查有没有撞名。 */
    private static volatile Root live;

    private NumenCommands() {}

    /**
     * 登记一格插件的指令。返回撤回它的句柄。登记与撤回都在下一次建指令树(服务器启动或 {@code /reload})时才进树或出树:
     * 原版建好的指令树是快照,不随这张表变。
     *
     * @throws IllegalStateException 和 {@code /numen} 下现有的一格或另一个插件的一格撞名
     */
    public static Handle plug(LiteralArgumentBuilder<CommandSourceStack> verb) {
        synchronized (PLUGGED) {
            Root root = live;
            if (root != null) {
                root.requireFree(verb.getLiteral());
            }
            PLUGGED.add(verb);
        }
        return Handle.once(() -> PLUGGED.remove(verb));
    }

    /**
     * {@code /numen} 这个根:固定的几格照常挂在它下面,插件的几格不挂,每次被读时从 {@link #PLUGGED} 现建(同一个登记同一个节点,
     * 缓存着)。原版建指令树时读这个根的子节点,读到的就是那一刻的固定几格加表里的插件指令;表是插件指令唯一存放的地方。
     */
    private static final class Root extends com.mojang.brigadier.tree.LiteralCommandNode<CommandSourceStack> {

        private final java.util.Map<LiteralArgumentBuilder<CommandSourceStack>, CommandNode<CommandSourceStack>> built =
                new java.util.IdentityHashMap<>();

        Root() {
            super(ROOT, null, FOR_PLAYERS, null, null, false);
        }

        private synchronized List<CommandNode<CommandSourceStack>> plugged() {
            List<CommandNode<CommandSourceStack>> out = new java.util.ArrayList<>();
            built.keySet().retainAll(PLUGGED);
            for (LiteralArgumentBuilder<CommandSourceStack> verb : PLUGGED) {
                out.add(built.computeIfAbsent(verb, LiteralArgumentBuilder::build));
            }
            return out;
        }

        /** 固定的一格;没有是 null。 */
        CommandNode<CommandSourceStack> fixed(String literal) {
            return super.getChild(literal);
        }

        void requireFree(String literal) {
            if (fixed(literal) != null || PLUGGED.stream().anyMatch(v -> v.getLiteral().equals(literal))) {
                throw new IllegalStateException("/" + ROOT + " " + literal + " is registered twice");
            }
        }

        @Override
        public java.util.Collection<CommandNode<CommandSourceStack>> getChildren() {
            List<CommandNode<CommandSourceStack>> out = new java.util.ArrayList<>(super.getChildren());
            out.addAll(plugged());
            return out;
        }

        @Override
        public CommandNode<CommandSourceStack> getChild(String name) {
            CommandNode<CommandSourceStack> own = super.getChild(name);
            return own != null ? own : plugged().stream().filter(n -> n.getName().equals(name)).findFirst().orElse(null);
        }

        @Override
        public java.util.Collection<? extends CommandNode<CommandSourceStack>> getRelevantNodes(
                com.mojang.brigadier.StringReader input) {
            String text = input.getRemaining();
            int space = text.indexOf(' ');
            String word = space < 0 ? text : text.substring(0, space);
            CommandNode<CommandSourceStack> node = getChild(word);
            return node == null ? List.of() : List.of(node);
        }
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        graft(dispatcher, Commands.literal("settings")
                .executes(ctx -> clientAction(ctx, ClientUiActionPayload.Action.OPEN_SETTINGS)));
        graft(dispatcher, Commands.literal("debug").executes(NumenCommands::toggleDebugText));
        graft(dispatcher, tokenCommand());
        graft(dispatcher, Commands.literal("drive").requires(Commands.hasPermission(com.dwinovo.numen.api.platform.Services.permissions().gameMaster()))
                .then(Commands.argument("companion", StringArgument.string())
                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(
                                companionsHere(server).map(body -> StringArgumentType.escapeIfRequired(body.getName().getString())),
                                builder)))
                        .then(Commands.argument("program", StringArgument.greedyString())
                                .executes(NumenCommands::drive))));
        // 插件的几格不在这里挂,见 Root;建树时就撞名的照旧在这里说清
        Root root = (Root) dispatcher.getRoot().getChild(ROOT);
        synchronized (PLUGGED) {
            for (LiteralArgumentBuilder<CommandSourceStack> verb : PLUGGED) {
                if (root.fixed(verb.getLiteral()) != null) {
                    throw new IllegalStateException("/" + ROOT + " " + verb.getLiteral() + " is registered twice");
                }
            }
            live = root;
        }
    }

    /**
     * 往 {@code /numen} 下挂一格。根由第一次挂的这一刻建出来,带着它的观众({@link #FOR_PLAYERS}):Brigadier 合并同名节点
     * 时留下先来的那一个的 {@code requires},所以根只在这里建。同名的一格已经在了就抛出:Brigadier 会把同名的两格悄悄
     * 并成一格,哪条管理指令与谁撞了,在服务器建指令树时就说清。
     */
    public static void graft(CommandDispatcher<CommandSourceStack> dispatcher,
                             LiteralArgumentBuilder<CommandSourceStack> node) {
        CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild(ROOT);
        if (root == null) {
            root = new Root();
            dispatcher.getRoot().addChild(root);
        }
        if (root.getChild(node.getLiteral()) != null) {
            throw new IllegalStateException("/" + ROOT + " " + node.getLiteral() + " is registered twice");
        }
        root.addChild(node.build());
    }

    /**
     * {@code /numen drive <同伴> <Lua 程序>}:管理员以她的身份在服务端跑一段 Lua 程序,和她自己写的程序同一个入口
     * ({@link com.dwinovo.numen.api.program.ServerPrograms})——读参数、权限层、执行、等她派的活收尾、回执都一样,回执说给发指令的人听。
     *
     * <p>这条 drive 自己正在执行:原版把一条指令执行当中调起的另一条排到它之后,程序要是在这里执行,它里面的原版指令要等这条
     * drive 跑完才跑。所以交给服务器的任务队列,等这条 drive 执行完再跑。
     */
    private static int drive(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack caller = ctx.getSource();
        String name = StringArgument.getString(ctx, "companion");
        List<NumenPlayer> named = companionsHere(caller.getServer()).filter(body -> body.getName().getString().equals(name)).toList();
        if (named.size() != 1) {
            caller.sendFailure(named.isEmpty() ? Component.translatable(Keys.COMMAND_NO_COMPANION_HERE, name)
                    : Component.translatable(Keys.COMMAND_SEVERAL_NAMED, named.size(), name));
            return 0;
        }
        NumenPlayer her = named.get(0);
        String program = StringArgument.getString(ctx, "program");
        MinecraftServer server = caller.getServer();
        server.schedule(new TickTask(server.getTickCount(), () -> com.dwinovo.numen.api.program.ServerPrograms.launch(her,
                "drive", program, com.dwinovo.numen.api.seat.ServerSeats.transport(),
                receipt -> report(caller, her, receipt))));
        return 1;
    }

    /**
     * 此刻在场的同伴,不论主人是谁:drive 是服主的调试入口。名字用字符串参数(中文名加引号),不用原版的玩家参数——
     * 那一个只认 16 个字符以内的英文名。
     */
    private static java.util.stream.Stream<NumenPlayer> companionsHere(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player instanceof NumenPlayer)
                .map(player -> (NumenPlayer) player);
    }

    /** 那段程序的回执,说给发 drive 的人听。 */
    private static void report(CommandSourceStack caller, NumenPlayer her, String resultJson) {
        JsonObject result = JsonParser.parseString(resultJson).getAsJsonObject();
        Component said = Component.literal(her.getName().getString() + ": " + result.get("message").getAsString());
        if (result.get("success").getAsBoolean()) {
            caller.sendSuccess(() -> said, false);
        } else {
            caller.sendFailure(said);
        }
    }

    /** {@code /numen debug}:翻转调试模式,主人的客户端聊天 UI 切到不过滤直出。 */
    private static int toggleDebugText(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer caller = ctx.getSource().getPlayerOrException();
        boolean on = DEBUG_TEXT.add(caller.getUUID());
        if (!on) {
            DEBUG_TEXT.remove(caller.getUUID());
        }
        NumenNetwork.sendToPlayer(caller, new ClientUiActionPayload(on
                ? ClientUiActionPayload.Action.DEBUG_TEXT_ON
                : ClientUiActionPayload.Action.DEBUG_TEXT_OFF));
        ctx.getSource().sendSuccess(() -> Component.translatable(on ? Keys.DEBUG_ON : Keys.DEBUG_OFF), false);
        return 1;
    }

    private static int clientAction(CommandContext<CommandSourceStack> ctx,
                                    ClientUiActionPayload.Action action)
            throws CommandSyntaxException {
        ServerPlayer caller = ctx.getSource().getPlayerOrException();
        NumenNetwork.sendToPlayer(caller, new ClientUiActionPayload(action));
        return 1;
    }

    // ==================== 外部大脑的令牌 ====================

    /** 令牌管哪几只:名下全部。 */
    private static final String ALL = "all";

    /**
     * {@code /numen token}:这里只解析——哪种身份({@link McpToken.Role} 的每一种一格)、管哪几只、几天——解析好的
     * 结果送回发令人的客户端去做({@link TokenOrderPayload}):令牌库在他的电脑上,明文不经过服务器。
     */
    private static LiteralArgumentBuilder<CommandSourceStack> tokenCommand() {
        LiteralArgumentBuilder<CommandSourceStack> create = Commands.literal("create");
        for (McpToken.Role role : McpToken.Role.values()) {
            create.then(Commands.literal(role.name().toLowerCase(Locale.ROOT))
                    .executes(ctx -> issueToken(ctx, role, false, 0))
                    .then(lasting(Commands.literal(ALL), role, false))
                    .then(lasting(Commands.argument("companion", StringArgument.string())
                            .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(
                                    companionsOf(server, ctx.getSource().entity()).map(StringArgumentType::escapeIfRequired),
                                    builder))),
                            role, true)));
        }
        return Commands.literal("token")
                .then(create)
                .then(Commands.literal("list").executes(ctx -> tokenOrder(ctx, new TokenOrderPayload.Order.Mine())))
                .then(Commands.literal("revoke").then(Commands.argument("id", StringArgument.word())
                        .executes(ctx -> tokenOrder(ctx,
                                new TokenOrderPayload.Order.Revoke(StringArgument.getString(ctx, "id"))))));
    }

    /** 管哪几只的那一格:到这里为止是不过期的,后面可以跟天数。 */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T lasting(T scope, McpToken.Role role,
                                                                                boolean named) {
        return scope.executes(ctx -> issueToken(ctx, role, named, 0))
                .then(Commands.argument("days", IntegerArgument.integer(1))
                        .executes(ctx -> issueToken(ctx, role, named, IntegerArgument.getInteger(ctx, "days"))));
    }

    /** 发令人名下同伴的名字(登出着的也算);发令的不是玩家就没有。 */
    private static java.util.stream.Stream<String> companionsOf(MinecraftServer server, Entity asker) {
        return !(asker instanceof ServerPlayer owner) ? java.util.stream.Stream.empty()
                : CompanionRegistry.get(server).ownedBy(owner.getUUID()).stream()
                        .map(entry -> entry.getValue().name());
    }

    private static int issueToken(CommandContext<CommandSourceStack> ctx, McpToken.Role role, boolean named, int days)
            throws CommandSyntaxException {
        ServerPlayer owner = ctx.getSource().getPlayerOrException();
        List<UUID> only = List.of();
        if (named) {
            String name = StringArgument.getString(ctx, "companion");
            only = Companions.idsByName(owner.level().getServer(), owner.getUUID(), name);
            if (only.isEmpty()) {
                ctx.getSource().sendFailure(Component.translatable(Keys.COMMAND_NO_SUCH_COMPANION, name));
                return 0;
            }
        }
        return tokenOrder(ctx, new TokenOrderPayload.Order.Create(role, only, days));
    }

    private static int tokenOrder(CommandContext<CommandSourceStack> ctx, TokenOrderPayload.Order order)
            throws CommandSyntaxException {
        NumenNetwork.sendToPlayer(ctx.getSource().getPlayerOrException(), new TokenOrderPayload(order));
        return 1;
    }
}
