package com.dwinovo.numen.plugins.minecraft.task.wait;

import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.LuaCodecs;
import com.dwinovo.numen.api.sdk.Seen;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.TaskRecord;
import net.minecraft.world.entity.Entity;

import java.util.Map;

/**
 * {@code time watch}:站着盯一只实体,到"关于它知道的事"里有了点名的那几个值、或看够了这么多刻为止。期限比看的时长多一点,
 * 只防卡死。
 */
public final class WatchTaskRecord extends TaskRecord<Seen> {

    /** 盯着的那一只。 */
    public final Entity target;
    /** 等的是什么:和"关于它知道的事"同一个样子的一张表(哪一个回答者、哪个字段、什么值),只写要等的那几个。 */
    public final Map<String, Map<String, Object>> wanted;
    /** 最多看到哪一刻(游戏刻,与身体所在维度同一个钟)。 */
    public final long until;
    /** 最多看几秒,回执里照写。 */
    public final double seconds;

    public WatchTaskRecord(ServerCall call, Entity target, Map<String, Map<String, Object>> wanted, double seconds) {
        super(call, call.her().level().getGameTime() + WaitTaskRecord.ticks(seconds) + 20);
        this.target = target;
        this.wanted = wanted;
        this.seconds = seconds;
        this.until = call.her().level().getGameTime() + WaitTaskRecord.ticks(seconds);
    }

    @Override
    public String describe() {
        return getToolName() + " " + EntityLabel.of(target) + " for " + LuaCodecs.literal(wanted) + " up to " + seconds + "s";
    }

    /** 给主人看的一句(头顶气泡、档案页),客户端按当前语言翻;{@link #describe()} 是给模型的。 */
    @Override
    public Activity activity() {
        Object shown = seconds == Math.rint(seconds) ? (Object) (long) seconds : (Object) seconds;
        return Activity.of("numen_minecraft.activity.watch", shown);
    }
}
