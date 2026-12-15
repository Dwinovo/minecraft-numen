package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.Wire;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.FriendlyByteBuf;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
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

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "numen_state");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeUUID(uuid);
        buf.writeBoolean(loaded);
        buf.writeCollection(items, FriendlyByteBuf::writeItem);
        buf.writeCollection(craft, FriendlyByteBuf::writeItem);
        buf.writeVarInt(selectedSlot);
        buf.writeItem(offhand);
        buf.writeBoolean(hold != null);
        if (hold != null) {
            Wire.writeText(buf, hold.reflex());
            Wire.writeText(buf, hold.sentence());
            Wire.writeText(buf, hold.activity().key());
            buf.writeCollection(hold.activity().args(), Wire::writeText);
            buf.writeVarLong(hold.since());
        }
    }

    public static NumenStatePayload read(FriendlyByteBuf buf) {
        UUID uuid = buf.readUUID();
        boolean loaded = buf.readBoolean();
        List<ItemStack> items = buf.readList(FriendlyByteBuf::readItem);
        List<ItemStack> craft = buf.readList(FriendlyByteBuf::readItem);
        int selectedSlot = buf.readVarInt();
        ItemStack offhand = buf.readItem();
        BodyHold hold = null;
        if (buf.readBoolean()) {
            String reflex = Wire.readText(buf);
            String sentence = Wire.readText(buf);
            String key = Wire.readText(buf);
            List<String> args = buf.readList(Wire::readText);
            hold = new BodyHold(reflex, sentence, new Activity(key, args), buf.readVarLong());
        }
        return new NumenStatePayload(uuid, loaded, items, craft, selectedSlot, offhand, hold);
    }

    @Override
    public NumenStatePayload shrunk(Predicate<NumenStatePayload> fits, int bytes, int budget) {
        return new NumenStatePayload(uuid, loaded, java.util.Collections.nCopies(items.size(), ItemStack.EMPTY),
                java.util.Collections.nCopies(craft.size(), ItemStack.EMPTY), selectedSlot, ItemStack.EMPTY, hold);
    }

    /** Client main thread. */
    public static void handle(NumenStatePayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.state.accept(p);
    }
}
