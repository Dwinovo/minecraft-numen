package com.dwinovo.numen.api.program;

import com.dwinovo.numen.api.agent.loop.Program;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * 工具口({@code CompanionToolPort})把她的 Lua 程序交给谁去跑:一整段程序送去,先听到受理(或没受理),跑完再听到结局
 * ({@link Program.Outcome});跑着的程序可以被当场切断;身体上的活可以叫停。座位把程序送到服务端,交给 {@link ServerPrograms}
 * ({@link LocalPrograms})。
 */
public interface ProgramHost {

    /**
     * 跑一段程序。受理就当场 {@code accepted},此后结局经 {@code ended} 恰好交回一次;没受理(并发上限、代数对不上、同伴不在)就只有
     * {@code ended},一张没能开跑的回执,没有 {@code accepted}。{@code accepted} 一定在 {@code ended} 之前。
     *
     * @param programId   这段程序的编号,调用方保证不重
     * @param description 她写的这段程序做什么的那一句
     */
    void run(UUID companion, String programId, String code, String description, Runnable accepted,
             Consumer<Program.Outcome> ended);

    /**
     * 这一轮被切断,叫这段程序当场停下。
     *
     * @param stopBody 身体活是不是一起叫停(叫停本身另走 {@link #stopBody}),回执照实说
     */
    void cutOff(UUID companion, String programId, boolean stopBody);

    /** 主人按停止:叫停她身体上在跑的活(程序另用 {@link #cutOff})。 */
    void stopBody(UUID companion);

    /** 到服务端的连接断了:还没交回的结局不会再来(服务端自己存着),等它们的回报口都丢掉。 */
    void lost();
}
