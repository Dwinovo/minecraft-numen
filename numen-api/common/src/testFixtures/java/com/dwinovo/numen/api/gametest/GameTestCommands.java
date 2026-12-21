package com.dwinovo.numen.api.gametest;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 用例要在服务器的指令树里放的原生指令(原版或别的模组那样的指令)。原版每载入一回资源建一次指令树、建好就是快照,运行中没法再往里加,
 * 所以用例在类初始化时(服务器起来之前)把登记的写法交到这里,加载器那头的测试小模组在它的指令登记事件里调 {@link #registerAll}。
 */
public final class GameTestCommands {

    private static final List<Consumer<CommandDispatcher<CommandSourceStack>>> REGISTRATIONS = new CopyOnWriteArrayList<>();

    private GameTestCommands() {}

    /** 下一次建指令树时登记的一批指令。 */
    public static void register(Consumer<CommandDispatcher<CommandSourceStack>> registration) {
        REGISTRATIONS.add(registration);
    }

    /** 加载器的指令登记事件里调:把交来的指令都登记进这一棵树。 */
    public static void registerAll(CommandDispatcher<CommandSourceStack> dispatcher) {
        REGISTRATIONS.forEach(registration -> registration.accept(dispatcher));
    }
}
