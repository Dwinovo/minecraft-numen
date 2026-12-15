package com.dwinovo.numen.api.agent.request;

import com.dwinovo.numen.api.network.payload.NumenStatePayload;
import com.dwinovo.numen.api.task.BodyHold;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 主人这一侧收到的她的身体状态:服务端经 {@link NumenStatePayload} 推来的一份,记下收到的时刻。背包块照它渲染
 * ({@link RuntimeState}),物品页照它画。
 *
 * <p>{@code loaded=false} = the body is asleep / not ours (no contents).
 * {@code craft} is the 2×2 crafting menu: indices 0-3 = grid, index 4 = result (may be empty).
 * {@code selectedSlot} indexes {@code items} for the main hand.
 * {@code hold} 是此刻独占她身体的本能({@link BodyHold});没有就是 null。
 * {@code nearby} 是她四周此刻的样子({@link Nearby}):只有服务端为这一轮请求现取的那份带着它,
 * 主人客户端收到的状态包里没有这一项({@link Nearby#NONE})。
 */
public record BodySnapshot(boolean loaded, List<ItemStack> items, List<ItemStack> craft,
                           int selectedSlot, ItemStack offhand, BodyHold hold,
                           long receivedAtMs, Nearby nearby) {

    /** 收到的这一包,盖上收到的时刻。 */
    public static BodySnapshot of(NumenStatePayload p, long receivedAtMs) {
        return new BodySnapshot(p.loaded(), p.items(), p.craft(), p.selectedSlot(), p.offhand(), p.hold(),
                receivedAtMs, Nearby.NONE);
    }

    /** 同一份,带上她四周此刻的样子。 */
    public BodySnapshot withNearby(Nearby nearby) {
        return new BodySnapshot(loaded, items, craft, selectedSlot, offhand, hold, receivedAtMs, nearby);
    }

    /** 主手那一格;槽位越界(空快照)时给空栈。 */
    public ItemStack mainHand() {
        return selectedSlot >= 0 && selectedSlot < items.size()
                ? items.get(selectedSlot)
                : ItemStack.EMPTY;
    }
}
