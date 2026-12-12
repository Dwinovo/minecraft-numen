package com.dwinovo.numen.plugins.minecraft.tools.command;

import com.dwinovo.numen.api.mc.Completions;
import com.dwinovo.numen.api.mc.Echo;
import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.sdk.Call;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.commands.Commands;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code minecraft.command}:原版与模组的指令,写法和玩家在聊天栏里敲的一样(前面的 {@code /} 可写可不写),以她自己的权限执行。
 *
 * <ol>
 *   <li><b>先解析</b>:以她的 {@code CommandSourceStack} 在服务器的指令树上解析。写不通(没有这条、服务器不让她用、参数写错)当场
 *       {@code bad_argument} 并附上用法,不打扰主人。能用哪些是服务器按她的权限等级定的,她的等级就是主人的({@link com.dwinovo.numen.api.config.Authority#commandLevel}),这里不放宽也不收紧。</li>
 *   <li><b>过权限层</b>:执行一行指令是动作 {@code command(根名)},放行、问主人、拒绝由权限层裁决。</li>
 *   <li><b>执行</b>:{@link Commands#performPrefixedCommand},和玩家在聊天栏里敲的是同一条路,加载器的指令事件照常。来源是她自己的,
 *       只把回话去处换成 {@link Echo}。</li>
 *   <li><b>值</b>:指令说的每一句与它返回的数;{@code help <指令>} 在原版那一行用法之后接上从 Brigadier 挖出的参数类型、例子与此刻
 *       的候选({@link BrigadierHelp})。没跑成是 {@code failed},数据里是同样的那几样。</li>
 * </ol>
 */
public final class CommandApi {

    /** {@code help}:不带参数列她此刻能执行的指令,带一条指令给出它的用法(自己从指令树上读,见 {@link #help})。 */
    private static final String HELP = "help";

    private CommandApi() {}

    public static void install(NumenApi numen) {
        numen.api("command", "Minecraft and mod commands, as a player types them in chat, with your owner's permission "
                + "level.", CommandApi.class);
    }

    /** 跑的那一行。 */
    public record Run(@Doc("A Minecraft or mod command exactly as a player types it in chat; the leading / may be "
            + "left out.") String command) {}

    /**
     * 一条指令跑完说了什么。
     *
     * @param command 跑的那一行,带 {@code /}
     */
    public record Ran(@Doc("The command as it ran, with its /.") String command,
                      @Doc("What it said, line by line.") List<String> output,
                      @Doc("The number the command returned.") int result) {}

    @Fn("Run one Minecraft or mod command and return what it said.")
    @Example("minecraft.command.run(\"help give\")")
    @Example("minecraft.command.run(\"time query daytime\")")
    @Note("The server decides which commands you may use at your owner's permission level; `minecraft.command.run(\"help\")` lists "
            + "them, and `minecraft.command.run(\"help give\")` shows one's usage with the types, examples and what you could "
            + "write next.")
    @Note("A command may need your owner's consent first; the call waits for the answer.")
    public static Pending<Ran> run(ServerCall call, Run args) {
        String line = args.command().strip();
        if (line.startsWith("/")) {
            line = line.substring(1).strip();
        }
        if (line.isEmpty()) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "there is no command to run.", Call.of("minecraft.command.run", HELP));
        }
        NumenPlayer her = call.her();
        CommandDispatcher<CommandSourceStack> dispatcher = her.getServer().getCommands().getDispatcher();
        String problem = problem(dispatcher, line, her.createCommandSourceStack());
        if (problem != null) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, problem, null);
        }
        String ran = line;
        return call.authorize(Action.command(line, dispatcher.getRoot())).then(allowed -> perform(her, ran));
    }

    /**
     * 这一行指令她此刻写不写得通;写得通返回 null。和服务器执行前做的是同一道检查,写不通时依次是 {@code error:} 为什么——根不存在、
     * 服务器不让她用这条、还是参数写错;{@code usage:} 这条的用法;{@code hint:} "你是不是要写"({@link Completions#didYouMean}),没有
     * 就是原版的 {@code help}。
     */
    public static String problem(CommandDispatcher<CommandSourceStack> dispatcher, String line, CommandSourceStack her) {
        ParseResults<CommandSourceStack> parse = dispatcher.parse(line, her);
        try {
            validate(parse);
            return null;
        } catch (CommandSyntaxException e) {
            String helpHint = "`" + Call.of("minecraft.command.run", HELP) + "` lists the commands you can run.";
            String root = line.split(" ", 2)[0];
            CommandNode<CommandSourceStack> node = dispatcher.getRoot().getChild(root);
            String nearest = Completions.didYouMean(parse);
            String hint = nearest.isEmpty() ? helpHint : nearest;
            if (node == null) {
                return Problem.of("there is no /" + root + " command on this server", null, hint);
            }
            if (!node.canUse(her)) {
                return Problem.of("the server does not let you use /" + root, null, helpHint);
            }
            return Problem.of(e.getMessage(), Call.of("minecraft.command.run",
                    dispatcher.getSmartUsage(dispatcher.getRoot(), her).get(node)), hint);
        }
    }

    /**
     * 这一代的原版把解析结果交给 {@code CommandDispatcher.execute} 才查,这里照它的查法先查一遍:没读完的输入、解析时抛的错、
     * 一条能执行的指令都没有。
     */
    private static void validate(ParseResults<CommandSourceStack> parse) throws CommandSyntaxException {
        if (parse.getReader().canRead()) {
            if (parse.getExceptions().size() == 1) {
                throw parse.getExceptions().values().iterator().next();
            }
            throw parse.getContext().getRange().isEmpty()
                    ? CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().createWithContext(parse.getReader())
                    : CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().createWithContext(parse.getReader());
        }
        for (CommandContextBuilder<CommandSourceStack> context = parse.getContext(); context != null;
             context = context.getChild()) {
            if (context.getCommand() != null) {
                return;
            }
        }
        throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().createWithContext(parse.getReader());
    }

    /**
     * 以她的身份执行,回话去处换成 {@link Echo}。{@code help <指令>} 跑成了,原版那一行用法之后接上从 Brigadier 挖出的几行。
     *
     * @throws ApiError {@link ErrorKind#FAILED}:没跑成,说它说了什么
     */
    private static Ran perform(NumenPlayer her, String line) {
        CommandDispatcher<CommandSourceStack> dispatcher = her.getServer().getCommands().getDispatcher();
        String[] words = line.split(" ", 2);
        if (words[0].equals(HELP)) {
            return help(her, dispatcher, line, words.length == 2 ? words[1] : "");
        }
        Echo.Outcome done = Echo.asHer(her, line);
        List<String> output = new ArrayList<>(done.lines());
        Ran ran = new Ran("/" + line, output, done.result());
        if (!done.succeeded()) {
            throw new ApiError(ErrorKind.FAILED, "/" + line + " failed: "
                    + (output.isEmpty() ? "(no output)" : String.join("\n", output)), null, ran);
        }
        return ran;
    }

    /**
     * {@code help}:她要的是指令树对某条指令的说明,直接从调度器上读,不执行任何叫 {@code help} 的指令——这个名字在有的服务端
     * 被别的帮助占着,那一条说的不是这棵树。用法一行一条({@link BrigadierHelp#usage},原版 {@code help} 的写法),
     * 带了指令的,再接上从 Brigadier 挖出的参数类型、例子与接下来能写什么。
     */
    private static Ran help(NumenPlayer her, CommandDispatcher<CommandSourceStack> dispatcher, String line, String command) {
        CommandSourceStack source = her.createCommandSourceStack();
        List<String> usage = BrigadierHelp.usage(dispatcher, command, source);
        if (usage == null) {
            throw new ApiError(ErrorKind.FAILED, "/" + line + " failed: "
                    + Component.translatable("commands.help.failed").getString(), null);
        }
        List<String> output = new ArrayList<>(usage);
        int result = output.size();
        if (!command.isEmpty()) {
            BrigadierHelp.mine(dispatcher, command, source).lines().filter(l -> !l.isBlank()).forEach(output::add);
        }
        return new Ran("/" + line, List.copyOf(output), result);
    }
}
