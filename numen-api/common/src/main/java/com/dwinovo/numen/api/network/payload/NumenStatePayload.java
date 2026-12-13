package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.Wire;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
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
 * <h2>为什么这里装的不只是背包</h2>
 * 饱食度、选中槽、副手早就在里面了 —— 它一直是<b>这具身体此刻的样子</b>,只是原来叫背包。
 * 身上的效果同理:模型每一轮都要读它才知道自己中没中毒、有没有抗性,而这类东西<b>一进对话
 * 历史就永远不会过期</b>,只能每次现挂。同一条通道、同一份快照,不必为每样状态另开一路。
 * 骑乘同理:她坐没坐在船上决定了"再点一次船"是不是废话、走路会驾船还是拒绝,
 * 模型必须实时看见。{@code vehicle} 是座驾的身份({@code EntityLabel},如 {@code boat@3f9a1c}),空串 = 没骑任何东西。
 * 身体状态片段({@code bodyState}:打头的 {@code <worn>} 与插件经 {@code NumenApi.contributeBodyState} 读的)同理:
 * 身体上的事实,同一份快照带过去;空串 = 没有插件要说什么。
 *
 * 本能此刻独占着身体时({@code hold},见 {@link BodyHold}),同一份快照里带着它说给两个读者的话;没有就是 null。
 *
 * <h2>装不下一个包时</h2>
 * 身体状态片段是插件给的,物品带着任意的组件(写满的书、装满的潜影盒),长短都不归这个包定。整包装不下时
 * ({@link #shrunk})先把身体状态换成一句说明;还装不下,背包也不带,说明里一并交代——她读到的是"这次没送到",
 * 不是一个空背包。
 */
public record NumenStatePayload(UUID uuid, boolean loaded, List<ItemStack> items,
                                List<ItemStack> craft, int foodLevel, float saturation,
                                int selectedSlot, ItemStack offhand,
                                List<MobEffectInstance> effects,
                                String vehicle, String bodyState, BodyHold hold)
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
        buf.writeVarInt(foodLevel);
        buf.writeFloat(saturation);
        buf.writeVarInt(selectedSlot);
        buf.writeItem(offhand);
        // 效果按 NBT 走:这一代没有 MobEffectInstance 的流编解码器,save/load 是它的原生序列化
        buf.writeCollection(effects, (b, effect) -> b.writeNbt(effect.save(new CompoundTag())));
        Wire.writeText(buf, vehicle);
        Wire.writeText(buf, bodyState);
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
        int foodLevel = buf.readVarInt();
        float saturation = buf.readFloat();
        int selectedSlot = buf.readVarInt();
        ItemStack offhand = buf.readItem();
        List<MobEffectInstance> effects = buf.readList(b -> MobEffectInstance.load(b.readNbt()));
        String vehicle = Wire.readText(buf);
        String bodyState = Wire.readText(buf);
        BodyHold hold = null;
        if (buf.readBoolean()) {
            String reflex = Wire.readText(buf);
            String sentence = Wire.readText(buf);
            String key = Wire.readText(buf);
            List<String> args = buf.readList(Wire::readText);
            hold = new BodyHold(reflex, sentence, new Activity(key, args), buf.readVarLong());
        }
        return new NumenStatePayload(uuid, loaded, items, craft, foodLevel, saturation,
                selectedSlot, offhand, effects, vehicle, bodyState, hold);
    }

    @Override
    public NumenStatePayload shrunk(Predicate<NumenStatePayload> fits, int bytes, int budget) {
        NumenStatePayload lighter = new NumenStatePayload(uuid, loaded, items, craft, foodLevel, saturation,
                selectedSlot, offhand, effects, vehicle, "<not_delivered>"
                + Wire.TO_CLIENT.tooBig("Your body state", bytes) + ", so it is left out this time.</not_delivered>", hold);
        if (fits.test(lighter)) {
            return lighter;
        }
        List<ItemStack> none = java.util.Collections.nCopies(items.size(), ItemStack.EMPTY);
        return new NumenStatePayload(uuid, loaded, none, java.util.Collections.nCopies(craft.size(), ItemStack.EMPTY),
                foodLevel, saturation, selectedSlot, ItemStack.EMPTY, effects, vehicle,
                "<not_delivered>" + Wire.TO_CLIENT.tooBig("Your body state with your inventory", bytes)
                        + ", so both are left out this time: the empty slots here are not your inventory."
                        + "</not_delivered>", hold);
    }

    /** Client main thread. */
    public static void handle(NumenStatePayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.state.accept(p);
    }
}
