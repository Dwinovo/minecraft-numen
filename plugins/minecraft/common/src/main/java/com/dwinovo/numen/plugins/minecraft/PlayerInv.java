package com.dwinovo.numen.plugins.minecraft;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Small adapter giving the companion task layer the {@code SimpleContainer}-style
 * inventory operations it grew up on (count / remove-by-type / add-with-leftover)
 * over the player's native {@link Inventory}. The Mob used a 27-slot
 * SimpleContainer; the player body uses its full Inventory (hotbar + main +
 * armor + offhand), all reachable via {@link Inventory#getContainerSize()} /
 * {@link Inventory#getItem(int)}.
 */
public final class PlayerInv {

    private PlayerInv() {}

    /**
     * 建造能动用的格数:快捷栏 + 主背包,<b>不含盔甲栏与副手</b>。
     *
     * <p>建造那一族(报价、逐格闸门、实扣)必须共用这一个数,而不是各写各的循环。这条
     * 口径分岔过两次,症状一模一样:一整叠木板放在副手,数 41 格的那一方说"料够了",
     * 数 36 格的那一方每格都判缺料——玩家看着手里那叠木板,而我们两张嘴说两样话。
     *
     * <p>为什么是 36 而不是 41:盔甲是穿在身上的,副手是她另一只手里握着的东西(演出要
     * 用),都不是"备料"。把它们算进可用材料,等于说她会拆自己的胸甲去砌墙。
     */
    public static final int BUILDABLE_SLOTS = 36;

    /** Total count of {@code item} across the whole inventory (armor + offhand included). */
    public static int count(Inventory inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(item)) n += s.getCount();
        }
        return n;
    }

    /**
     * 背着的数量:只数 36 个主格(含快捷栏),穿在身上和副手握着的不算。
     * "它离开了背包"这类判断要用这一个——{@link #count} 含盔甲槽,头盔从手里挪到头上数量不变。
     */
    public static int carriedCount(Inventory inv, Item item) {
        return carriedCount(inv, s -> s.is(item));
    }

    /** 背着的、{@code which} 认的物品一共多少个;口径同 {@link #carriedCount(Inventory, Item)}。 */
    public static int carriedCount(Inventory inv, java.util.function.Predicate<ItemStack> which) {
        int n = 0;
        for (int i = 0; i < Math.min(BUILDABLE_SLOTS, inv.getNonEquipmentItems().size()); i++) {
            ItemStack s = inv.getNonEquipmentItems().get(i);
            if (!s.isEmpty() && which.test(s)) n += s.getCount();
        }
        return n;
    }

    /** 建造口径的存量:只数 {@link #BUILDABLE_SLOTS} 格。报价与实扣共用这一个。 */
    public static int buildableCount(Inventory inv, Item item) {
        int limit = Math.min(BUILDABLE_SLOTS, inv.getNonEquipmentItems().size());
        int n = 0;
        for (int i = 0; i < limit; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(item)) n += s.getCount();
        }
        return n;
    }

    /** 36 个主格(含快捷栏)里空着几格;盔甲栏与副手不算。 */
    public static int emptySlots(Inventory inv) {
        return (int) inv.getNonEquipmentItems().stream().filter(ItemStack::isEmpty).count();
    }

    /** 开着 {@code menu} 时背包里还放得下几件这种东西:空格按一整叠算,同样东西没满的格算它还差的;盔甲栏与副手不算。 */
    public static int room(AbstractContainerMenu menu, Inventory inv, ItemStack stack) {
        int room = 0;
        for (Slot slot : menu.slots) {
            if (slot.container != inv || slot.getContainerSlot() >= BUILDABLE_SLOTS) {
                continue;
            }
            ItemStack there = slot.getItem();
            if (there.isEmpty()) {
                room += slot.getMaxStackSize(stack);
            } else if (ItemStack.isSameItemSameComponents(there, stack)) {
                room += slot.getMaxStackSize(there) - there.getCount();
            }
        }
        return room;
    }

    /**
     * Add {@code stack} to the inventory; returns whatever didn't fit (empty if
     * all fit). Mirrors {@code SimpleContainer.addItem}'s leftover contract over
     * {@link Inventory#add(ItemStack)} (which mutates the stack down by what fit).
     */
    public static ItemStack add(Inventory inv, ItemStack stack) {
        inv.add(stack);
        return stack;   // Inventory.add consumed what fit; remainder stays here
    }
}
