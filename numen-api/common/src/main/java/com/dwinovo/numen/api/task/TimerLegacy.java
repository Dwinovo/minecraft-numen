package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.records.TimerBook;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * 有数据库以前她给自己定的提醒:存档数据 {@code numen_timers},里面 {@code timers} 一张表,每项是编号、同伴 UUID、到点的主世界游戏刻、
 * 一句话(还有一个不再用的 {@code nextId} 计数器)。这里把它读出来、交给 {@link TimerBook},是账的库结构里"带进旧数据"的那一步
 * ({@link #importFrom}):每一项成为一个她自己定的提醒,编号照旧。
 *
 * <p>读不通的项记一条错误日志、不带进来;别的项照读。旧文件不动。
 */
public final class TimerLegacy {

    /** 存档数据的名字。 */
    static final String DATA_NAME = "numen_timers";
    private static final String TIMERS = "timers";

    /** 旧存档里的一项。 */
    record Old(String id, UUID companion, long due, String reason) {
    }

    private static final Codec<Old> OLD = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(Old::id),
            UUIDUtil.STRING_CODEC.fieldOf("companion").forGetter(Old::companion),
            Codec.LONG.fieldOf("due").forGetter(Old::due),
            Codec.STRING.fieldOf("reason").forGetter(Old::reason)
    ).apply(i, Old::new));

    private TimerLegacy() {}

    /**
     * 把旧文件里的提醒写进账。每项按(同伴,编号)整条换进去,所以同一个文件跑几次行都一样。文件读不通是整步失败:
     * 库开不了,比悄悄丢掉她的提醒好查。
     */
    public static Step importFrom(LegacySavedData files) {
        return tx -> files.read(DATA_NAME).ifPresent(saved -> {
            for (Old old : decode(saved)) {
                TimerBook.put(tx, old.companion().toString(), new TimerBook.Timer(old.id(), old.due(), OptionalLong.empty(),
                        old.reason(), Timers.BY_HER));
            }
        });
    }

    /** 一份存档数据里的全部提醒。 */
    static List<Old> decode(CompoundTag tag) {
        List<Old> out = new ArrayList<>();
        for (Tag element : tag.getList(TIMERS, Tag.TAG_COMPOUND)) {
            DataResult<Old> parsed = OLD.parse(NbtOps.INSTANCE, element);
            parsed.result().ifPresentOrElse(out::add, () ->
                    Constants.LOG.error("[numen-task] the timer save has unreadable content: {}", parsed.error().orElseThrow().message()));
        }
        return out;
    }
}
