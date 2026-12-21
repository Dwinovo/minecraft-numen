package com.dwinovo.numen.api.entity;

import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.List;

/**
 * 翻她背包的那个容器:上半是她身上的(穿戴的四件、副手、背包三排、快捷栏),下半是翻的人自己的背包。怎么点、怎么拖、怎么分堆是原版容器的事,
 * 这里只说有哪些格子、格子在哪、Shift 点一下往哪边送。
 *
 * <p>两边各建一个,和马的背包一样:服务端的那个格子落在她真的背包上;客户端的落在一只同样大小的空容器上,内容由原版的容器同步填。
 * 格子的位置原版记在菜单里,所以这扇窗的版式也在这里:画窗口的那一边照 {@link #WIDTH}、{@link #HEIGHT}、各行的纵坐标与各格自己的坐标画。
 */
public final class BackpackMenu extends AbstractContainerMenu {

    /** 一格的边长;格子里的物品比它小一圈,四边各让 1。 */
    public static final int CELL = 18;
    public static final int WIDTH = 178, HEIGHT = 227;
    /** 最左一格的左缘。 */
    public static final int LEFT = 8;
    /** 各行的上缘:标题、她穿戴的、她的背包三排、她的快捷栏、中间那道线、翻的人那一半的标签、他的背包三排、他的快捷栏。 */
    public static final int HEAD_Y = 6, WORN_Y = 24, HER_MAIN_Y = 45, HER_HOTBAR_Y = 102, RULE_Y = 126, LABEL_Y = 130,
            OWN_MAIN_Y = 144, OWN_HOTBAR_Y = 201;
    public static final int HEAD_H = 14, LABEL_H = 11;

    /** 她穿戴的各格从左到右是哪个部位;副手那一格单独靠右。 */
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET);
    private static final int COLUMNS = 9, MAIN_ROWS = 3;

    private final Player wearer;
    private final Runnable closed;
    /** 她的格子有多少个(排在前面);之后是翻的人自己的。 */
    private final int hers;
    /** 她穿戴的格子有多少个(排在最前面)。 */
    private final int worn;

    /**
     * @param own    翻的人自己的背包
     * @param hers   她的背包,格子的编号照玩家背包的排法
     * @param wearer 她:穿戴的规矩问她
     * @param closed 这扇窗关上之后做的事
     */
    public BackpackMenu(int containerId, Inventory own, Container hers, Player wearer, Runnable closed) {
        super(null, containerId);
        checkContainerSize(hers, Inventory.SLOT_OFFHAND + 1);
        this.wearer = wearer;
        this.closed = closed;
        for (int i = 0; i < ARMOR.size(); i++) {
            EquipmentSlot at = ARMOR.get(i);
            addSlot(new Worn(hers, wearer, at, at.getIndex(Inventory.INVENTORY_SIZE), cellX(i), WORN_Y + 1));
        }
        addSlot(new Worn(hers, wearer, EquipmentSlot.OFFHAND, Inventory.SLOT_OFFHAND, cellX(COLUMNS - 1), WORN_Y + 1));
        this.worn = slots.size();
        storage(hers, HER_MAIN_Y, HER_HOTBAR_Y);
        this.hers = slots.size();
        storage(own, OWN_MAIN_Y, OWN_HOTBAR_Y);
    }

    /** 一只玩家背包的三排与快捷栏。 */
    private void storage(Container inventory, int mainY, int hotbarY) {
        for (int row = 0; row < MAIN_ROWS; row++) {
            for (int col = 0; col < COLUMNS; col++) {
                addSlot(new Cell(inventory, COLUMNS + row * COLUMNS + col, cellX(col), mainY + row * CELL + 1, Slot.Section.INVENTORY));
            }
        }
        for (int col = 0; col < COLUMNS; col++) {
            addSlot(new Cell(inventory, col, cellX(col), hotbarY + 1, Slot.Section.HOTBAR));
        }
    }

    private static int cellX(int column) {
        return LEFT + column * CELL + 1;
    }

    /** 这个人此刻够不够得着她的背包:她活着、在同一个世界、在原版翻别人背包的距离之内。能不能开、开着还作不作数都问这一处。 */
    public static boolean reachable(Player viewer, Player her) {
        return her.isAlive() && her.level() == viewer.level() && viewer.isWithinEntityInteractionRange(her, 4.0);
    }

    /** 这一格是不是她的(不是翻的人自己的)。 */
    public boolean hers(Slot slot) {
        return slot.index < hers;
    }

    @Override
    public boolean stillValid(Player player) {
        return reachable(player, wearer);
    }

    /** Shift 点一下:她的送到翻的人那边;翻的人的送到她那边,穿得上的先穿上,其余进她的背包。 */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot from = slots.get(index);
        if (!from.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = from.getItem();
        ItemStack before = stack.copy();
        boolean moved = index < hers ? moveItemStackTo(stack, hers, slots.size(), true) : toHer(stack);
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            from.setByPlayer(ItemStack.EMPTY);
        } else {
            from.setChanged();
        }
        return before;
    }

    private boolean toHer(ItemStack stack) {
        EquipmentSlot place = wearer.getEquipmentSlotForItem(stack);
        for (int i = 0; i < worn; i++) {
            if (((Worn) slots.get(i)).equipment == place && moveItemStackTo(stack, i, i + 1, false)) {
                return true;
            }
        }
        return moveItemStackTo(stack, worn, hers, false);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        closed.run();
    }

    /** 这扇窗里的一格。指着它时底色怎么变归画窗口的那一边,原版盖上去的那块高亮不要。 */
    private static class Cell extends Slot {

        Cell(Container container, int slot, int x, int y, Section section) {
            super(container, slot, x, y, section);
        }

        @Override
        public boolean isHighlightable() {
            return false;
        }
    }

    /** 她穿戴的一格,规矩照原版玩家自己背包里的那几格:护甲的格子只收穿在这个部位的、一格一件、绑定诅咒的脱不下来;手上拿什么都行。 */
    public static final class Worn extends Cell {

        private final Player wearer;
        private final EquipmentSlot equipment;

        Worn(Container container, Player wearer, EquipmentSlot equipment, int slot, int x, int y) {
            super(container, slot, x, y, Section.EQUIPMENT);
            this.wearer = wearer;
            this.equipment = equipment;
        }

        /** 这一格是哪个部位。 */
        public EquipmentSlot equipment() {
            return equipment;
        }

        @Override
        public void setByPlayer(ItemStack now, ItemStack was) {
            wearer.onEquipItem(equipment, was, now);
            super.setByPlayer(now, was);
        }

        @Override
        public int getMaxStackSize() {
            return equipment.isArmor() ? 1 : super.getMaxStackSize();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !equipment.isArmor() || equipment == wearer.getEquipmentSlotForItem(stack);
        }

        @Override
        public boolean mayPickup(Player player) {
            ItemStack on = getItem();
            boolean stuck = equipment.isArmor() && !on.isEmpty() && !player.isCreative()
                    && EnchantmentHelper.has(on, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
            return !stuck && super.mayPickup(player);
        }
    }
}
