package com.dwinovo.numen.plugins.minecraft.tools.time;

import net.minecraft.util.Mth;
import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.plugins.minecraft.task.wait.WaitTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.wait.WatchTaskRecord;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.Seen;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;

import java.util.Map;
import java.util.Optional;

/**
 * {@code minecraft.time}:让程序停一会儿。{@code wait} 是站着等的那一段身体活,和别的活一样占着身体、主人一喊停就停;{@code watch}
 * 是站着盯一只实体、到关于它知道的事里有了点名的那几个值为止,每刻看一眼;等到某件事成立为止是 Lua 模块 {@code minecraft.time.wait_until},
 * 一下一下地等着看,适合几秒看一眼就够的事。
 */
public final class TimeApi {

    private TimeApi() {}

    public static void install(NumenApi numen) {
        numen.api("time", "Pausing your program: waiting a while where you stand, or until an entity you watch "
                + "is as you name.", TimeApi.class);
    }

    /** 等多久。 */
    public record Wait(@Doc("How long to wait, in seconds (0.05-600).") double seconds) {}

    @Fn("Stand where you are for a number of seconds, then go on.")
    @Example("minecraft.time.wait(5)")
    // 一次至多等十分钟:再久的是 numen.task.timer 的事,身体不必站着
    @Note("It holds your body like any job: your owner's stop ends it early, and a stopped wait raises interrupted. "
            + "Up to 600 seconds; for longer, numen.task.timer reminds you without standing still.")
    @Note("Returns how many seconds you actually waited.")
    @SeeAlso("numen.task.timer")
    public static Job<Double> wait(ServerCall call, Wait args) {
        return Job.of(new WaitTaskRecord(call, args.seconds()));
    }

    /** 最多看多久:和 {@code wait} 同一个范围。 */
    private static final double MIN_SECONDS = 0.05;
    private static final double MAX_SECONDS = 600;
    private static final double DEFAULT_WATCH_SECONDS = 60;

    /** 盯着谁、等它怎样、最多多久。 */
    public record Watch(@Doc("The entity to watch: an Entity from minecraft.scan.entities, or its id (zombie@3f9a1c).")
                        EntityRef entity,
                        @Doc("What to wait for: a table shaped like the details minecraft.scan.entity gives for it, "
                                + "holding only the values you wait for ({tame = {sitting = true}}).")
                        Map<String, Map<String, Object>> details,
                        @Doc("How long to watch at most, in seconds (0.05-600).")
                        @Omitted("watch for up to 60 seconds") Optional<Double> timeout) {}

    @Fn("Stand and watch one entity until its details hold the values you name, or the time is up.")
    @Example("local seen = minecraft.time.watch(bobber, {fishing = {bite = true}}, {timeout = 60})\n"
            + "if seen.details.fishing.bite then minecraft.use.item() end")
    @Note("It looks every tick and returns the entity in full, as minecraft.scan.entity does: as it was the moment "
            + "its details held every value you named (at once when they already do; fields you did not name are "
            + "not compared), or as it is once timeout seconds have passed. Read the field in what it returns to "
            + "tell which.")
    @Note("An entity that is gone (dead, unloaded, taken in) fails with not_found.")
    @Note("It holds your body like any job: your owner's stop ends it early, and a stopped watch raises "
            + "interrupted. One call however long it takes: for something that lasts only a second or two, "
            + "this sees it where checking in a loop would miss it.")
    @SeeAlso({"minecraft.scan.entity", "minecraft.time.wait"})
    public static Job<Seen> watch(ServerCall call, Watch args) {
        double seconds = Mth.clamp(args.timeout().orElse(DEFAULT_WATCH_SECONDS), MIN_SECONDS, MAX_SECONDS);
        if (args.details().values().stream().allMatch(Map::isEmpty)) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "the details to wait for name no value",
                    "name at least one, as minecraft.scan.entity shows it: {tame = {sitting = true}}");
        }
        return Job.of(new WatchTaskRecord(call, call.entity(args.entity()), args.details(), seconds));
    }
}
