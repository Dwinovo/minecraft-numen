package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.Wire;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Server → Client: a companion's 36 main backpack slots. Sent both as the answer to
 * {@link RequestStatePayload} (the Items tab asking) and unprompted whenever her
 * inventory actually changes, so the agent loop can state what she carries without
 * spending a turn on {@code status_self}. {@code loaded=false} means the body is
 * asleep in unloaded chunks (or not the requester's) — no contents.
 *
 * <p>{@code selectedSlot} and {@code offhand} ride along rather than being read off the
 * client-side entity: vanilla only syncs equipment for entities the client is tracking,
 * so once she walks out of view the hands would go blank while the backpack (pushed from
 * the server) stayed readable. Two fields buy one answer that is the same everywhere.
 *
 * <p>选中槽、副手随背包一起过去,是同一份快照:主人的界面画的就是这一份。给模型看的身体状态(血量、效果、骑乘……)不走这个包:
 * 它在服务端每一轮现问现写({@code RuntimeState#stateXml}),随座位的 {@code state/get} 去大脑。
 *
 * 本能此刻独占着身体时({@code hold},见 {@link BodyHold}),同一份快照里带着它说给两个读者的话;没有就是 null。
 *
 * <h2>装不下一个包时</h2>
 * 物品带着任意的组件(写满的书、装满的潜影盒),长短不归这个包定。整包装不下时({@link #shrunk})背包与合成格不带,换成空格。
 */
public record NumenStatePayload(UUID uuid, boolean loaded, List<ItemStack> items,
                                List<ItemStack> craft, int selectedSlot, ItemStack offhand, BodyHold hold)
        implements CustomPacketPayload, Wire.Oversized<NumenStatePayload> {

    public static final Type<NumenStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "numen_state"));

    /** 手写而不是 {@code composite}:后者最多拼 6 个分量,这里有七个。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, NumenStatePayload> STREAM_CODEC =
            StreamCodec.of(NumenStatePayload::write, NumenStatePayload::read);

    private static void write(RegistryFriendlyByteBuf buf, NumenStatePayload p) {
        UUIDUtil.STREAM_CODEC.encode(buf, p.uuid());
        ByteBufCodecs.BOOL.encode(buf, p.loaded());
        ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, p.items());
        ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, p.craft());
        ByteBufCodecs.VAR_INT.encode(buf, p.selectedSlot());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.offhand());
        ByteBufCodecs.BOOL.encode(buf, p.hold() != null);
        if (p.hold() != null) {
            Wire.TO_CLIENT.text().encode(buf, p.hold().reflex());
            Wire.TO_CLIENT.text().encode(buf, p.hold().sentence());
            Wire.TO_CLIENT.text().encode(buf, p.hold().activity().key());
            Wire.TO_CLIENT.text().apply(ByteBufCodecs.list()).encode(buf, p.hold().activity().args());
            ByteBufCodecs.VAR_LONG.encode(buf, p.hold().since());
        }
    }

    private static NumenStatePayload read(RegistryFriendlyByteBuf buf) {
        UUID uuid = UUIDUtil.STREAM_CODEC.decode(buf);
        boolean loaded = ByteBufCodecs.BOOL.decode(buf);
        List<ItemStack> items = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf);
        List<ItemStack> craft = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf);
        int selectedSlot = ByteBufCodecs.VAR_INT.decode(buf);
        ItemStack offhand = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        BodyHold hold = null;
        if (ByteBufCodecs.BOOL.decode(buf)) {
            String reflex = Wire.TO_CLIENT.text().decode(buf);
            String sentence = Wire.TO_CLIENT.text().decode(buf);
            String key = Wire.TO_CLIENT.text().decode(buf);
            List<String> args = Wire.TO_CLIENT.text().apply(ByteBufCodecs.list()).decode(buf);
            hold = new BodyHold(reflex, sentence, new Activity(key, args), ByteBufCodecs.VAR_LONG.decode(buf));
        }
        return new NumenStatePayload(uuid, loaded, items, craft, selectedSlot, offhand, hold);
    }

    @Override
    public NumenStatePayload shrunk(Predicate<NumenStatePayload> fits, int bytes, int budget) {
        return new NumenStatePayload(uuid, loaded, java.util.Collections.nCopies(items.size(), ItemStack.EMPTY),
                java.util.Collections.nCopies(craft.size(), ItemStack.EMPTY), selectedSlot, ItemStack.EMPTY, hold);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client main thread. */
    public static void handle(NumenStatePayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.state.accept(p);
    }
}
