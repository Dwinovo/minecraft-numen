package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.entity.Attendance;
import com.dwinovo.numen.api.entity.CompanionOption;
import com.dwinovo.numen.api.network.Wire;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ByIdMap;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;

/**
 * Server → Client: 这位主人名下<b>存在的</b>同伴,以及这份名册属于哪个世界。
 *
 * <p>"存在"取自持久的 {@link com.dwinovo.numen.api.entity.CompanionRegistry},不是玩家列表:
 * 休眠的同伴也在册,因为她们确实还存在。<b>客户端据此对账并删除
 * 已遣散同伴的本地数据</b>,所以这份名册的语义必须是"存在",而不是"此刻站在世界里"
 * ——用后者做过一版,结果是同伴一休眠、或者换个存档,数据就被误删。
 *
 * <p>{@code worldId} 让"不在名册上"这句话有了作用域:客户端的
 * {@code config/numen/companions/} 是跨存档共用的,不知道名册属于哪个世界就没法安全对账。
 *
 * <p>{@code options} 是插件声明的同伴设置(每只同伴都有这几项),每一行的 {@code options} 是她这几项<b>此刻生效</b>的选项
 * (设置的标识 → 选项的标识,没选过的已按默认补上),主人改一项用 {@link SetCompanionOptionPayload}。
 *
 * <p>推送时机:主人登录、召唤、下线、删除、被请出服务器——任何"存在状态"的变化。
 */
public record CompanionListPayload(String worldId, List<Entry> companions, List<CompanionOption> options)
        implements CustomPacketPayload {

    /** Cap defends against absurd input; nobody owns hundreds of companions. */
    public static final int MAX = 64;
    /** 声明的设置、一项设置的选项,各至多这么多。 */
    public static final int MAX_OPTIONS = 64;

    private static void writeOption(FriendlyByteBuf buf, CompanionOption option) {
        Wire.writeText(buf, option.id());
        Wire.writeText(buf, option.nameKey());
        Wire.writeText(buf, option.icon());
        buf.writeCollection(option.choices(), (b, choice) -> {
            Wire.writeText(b, choice.id());
            Wire.writeText(b, choice.nameKey());
        });
        Wire.writeText(buf, option.fallback());
    }

    private static CompanionOption readOption(FriendlyByteBuf buf) {
        return new CompanionOption(Wire.readText(buf), Wire.readText(buf), Wire.readText(buf),
                Wire.readList(buf, MAX_OPTIONS, b -> new CompanionOption.Choice(Wire.readText(b), Wire.readText(b))),
                Wire.readText(buf));
    }

    /** 一行。{@code creative} 是此刻的游戏模式(不在场按生存),
     *  编辑卡的模式格用它显示当前值。{@code skinRef} 是她穿的是签名缓存里的哪一张(没有是空串)。{@code outside} 是她被留在外面的状态与原因(主人让她下线、服务器把她请出去,见
     *  {@link Attendance.Outside}):留在外面的不在世界里,等主人再召唤。 */
    public record Entry(UUID uuid, String name, boolean creative, Attendance.Outside outside, String skinRef,
                        Map<String, String> options) {

        public Entry {
            options = Map.copyOf(options);
        }

        private static final IntFunction<Attendance.Why> WHY = ByIdMap.continuous(Attendance.Why::ordinal,
                Attendance.Why.values(), ByIdMap.OutOfBoundsStrategy.ZERO);

        void write(FriendlyByteBuf buf) {
            buf.writeUUID(uuid);
            Wire.writeText(buf, name);
            buf.writeBoolean(creative);
            buf.writeVarInt(outside.why().ordinal());
            Wire.writeText(buf, outside.reason());
            Wire.writeText(buf, skinRef);
            buf.writeMap(options, Wire::writeText, Wire::writeText);
        }

        static Entry read(FriendlyByteBuf buf) {
            UUID uuid = buf.readUUID();
            String name = Wire.readText(buf);
            boolean creative = buf.readBoolean();
            Attendance.Why why = WHY.apply(buf.readVarInt());
            String reason = Wire.readText(buf);
            String skinRef = Wire.readText(buf);
            Map<String, String> options = Wire.readMap(buf, MAX_OPTIONS, Wire::readText, Wire::readText);
            return new Entry(uuid, name, creative, new Attendance.Outside(why, reason), skinRef, options);
        }
    }

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "companion_list");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        Wire.writeText(buf, worldId);
        buf.writeCollection(companions, (b, entry) -> entry.write(b));
        buf.writeCollection(options, CompanionListPayload::writeOption);
    }

    public static CompanionListPayload read(FriendlyByteBuf buf) {
        return new CompanionListPayload(Wire.readText(buf), Wire.readList(buf, MAX, Entry::read),
                Wire.readList(buf, MAX_OPTIONS, CompanionListPayload::readOption));
    }

    /** Client-side handler. Runs on the client main thread (network layer arranges that). */
    public static void handle(CompanionListPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.companionList.accept(p);
    }
}
