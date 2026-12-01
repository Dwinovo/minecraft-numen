package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.entity.Attendance.Outside;
import com.dwinovo.numen.api.entity.Attendance.Why;
import com.dwinovo.numen.api.records.RosterBook;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 有数据库以前的名册:存档数据 {@code numen_companions},里面 {@code companions} 一张表(同伴 UUID → 一条),外加这个世界的身份 {@code worldId}。
 * 这是那个文件格式<b>唯一</b>的解码处:{@link #importFrom} 把它交给 {@link RosterBook}(账的库结构里"带进旧数据"的那一步),
 * {@link #decode} 也让旧会话文件的导入({@code LegacyConversations})认出各同伴当时的 {@code conversation}。
 *
 * <p>旧文件里现在不再用的字段读时一律忽略:{@code sharedWith}、{@code diedAt}、{@code deathCause},以及旧版本按一行命令记下的活 {@code taskArgs}
 * ——那一行命令这一版不再跑,不带进来。{@code removedFor} 是旧版本"被服务器请出去"的理由,读进来当作服务器请出去的状态。
 * 旧文件原样留着,从不写、不删。
 */
public final class RosterLegacy {

    /** 存档数据的名字。 */
    public static final String DATA_NAME = "numen_companions";

    /**
     * 旧文件里的一只同伴:现在的名册条目,和旧存档里记的她当时的对话记录是哪一份会话({@code conversation},没有就是 null)。
     * 运行时没有任何地方读那个会话;只有数据库的导入据此认出旧会话文件是谁的。
     */
    public record Old(CompanionRegistry.Entry entry, UUID conversation) {
    }

    /** 旧文件里的全部:每只同伴,与这个世界的身份(没有就是空串)。 */
    public record Saved(Map<UUID, Old> companions, String worldId) {
    }

    private static final Codec<Outside> OUTSIDE = RecordCodecBuilder.create(i -> i.group(
            Codec.stringResolver(w -> w.name().toLowerCase(Locale.ROOT), RosterLegacy::whyOf)
                    .fieldOf("why").forGetter(Outside::why),
            Codec.STRING.optionalFieldOf("reason", "").forGetter(Outside::reason)
    ).apply(i, Outside::new));

    private static Why whyOf(String name) {
        for (Why why : Why.values()) {
            if (why.name().equalsIgnoreCase(name)) return why;
        }
        return null;
    }

    private static final Codec<Old> OLD = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(o -> o.entry().name()),
            UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(o -> o.entry().owner()),
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(o -> o.entry().dimension()),
            BlockPos.CODEC.fieldOf("pos").forGetter(o -> o.entry().pos()),
            Codec.STRING.optionalFieldOf("skinValue", "").forGetter(o -> o.entry().skinValue()),
            Codec.STRING.optionalFieldOf("skinSig", "").forGetter(o -> o.entry().skinSig()),
            Codec.STRING.optionalFieldOf("skinRef", "").forGetter(o -> o.entry().skinRef()),
            Codec.STRING.optionalFieldOf("taskName", "").forGetter(o -> o.entry().taskName()),
            Codec.STRING.optionalFieldOf("taskLua", "").forGetter(o -> o.entry().taskLua()),
            Codec.STRING.optionalFieldOf("removedFor", "").forGetter(o -> ""),
            OUTSIDE.optionalFieldOf("outside", Outside.NONE).forGetter(o -> o.entry().outside()),
            Codec.LONG.optionalFieldOf("leftAt", -1L).forGetter(o -> o.entry().leftAt()),
            UUIDUtil.STRING_CODEC.optionalFieldOf("conversation").forGetter(o -> Optional.ofNullable(o.conversation()))
    ).apply(i, (name, owner, dimension, pos, skinValue, skinSig, skinRef, taskName, taskLua, removedFor, outside, leftAt, conversation) ->
            new Old(new CompanionRegistry.Entry(name, owner, dimension, pos, skinValue, skinSig, skinRef, taskName, taskLua,
                    removedFor.isEmpty() ? outside : Outside.byServer(removedFor), leftAt), conversation.orElse(null))));

    private static final Codec<Saved> SAVED = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, OLD).fieldOf("companions").forGetter(Saved::companions),
            Codec.STRING.optionalFieldOf("worldId", "").forGetter(Saved::worldId)
    ).apply(i, Saved::new));

    private RosterLegacy() {}

    /**
     * 把旧文件里的名册写进账:每只同伴按标识整行换进去,旧文件有世界身份就一并存下,所以同一个文件跑几次行都一样。
     * 没有旧文件什么也不做。文件读不通是整步失败:库开不了,比悄悄丢掉全世界的同伴好查。
     */
    public static Step importFrom(LegacySavedData files) {
        return tx -> files.read(DATA_NAME).ifPresent(tag -> {
            Saved saved = decode(tag);
            for (Map.Entry<UUID, Old> companion : saved.companions().entrySet()) {
                RosterBook.put(tx, CompanionRegistry.row(companion.getKey(), companion.getValue().entry()));
            }
            if (!saved.worldId().isBlank()) {
                RosterBook.setWorldId(tx, saved.worldId());
            }
        });
    }

    /** 一份存档数据里存的那段名册;解不出来抛出。 */
    public static Saved decode(CompoundTag saved) {
        return SAVED.parse(NbtOps.INSTANCE, saved)
                .getOrThrow(error -> new IllegalStateException("Cannot read the saved companion registry: " + error));
    }
}
