package com.dwinovo.numen.api.publicbot;

import java.util.function.IntConsumer;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.equipment.Equippable;

/**
 * 公共 AI 的背包菜单，服务端和客户端共用。
 *
 * 线路协议沿用原版 6 行箱子（GENERIC_9x6，54 格 + 玩家 36 格），所以没装客户端的玩家看到的是箱子界面；
 * 装了 numen-public 客户端的玩家会换成自绘界面（见 client 包），格子编号完全一致。
 *
 * <pre>
 * 0-3   头盔 胸甲 护腿 靴子      4 说明    5 副手    6-7 装饰    8 状态
 * 9-17  快捷栏 0-8（主手 = 其中选中的一格）
 * 18-26 选择行：点第 k 格 = 让 bot 改拿快捷栏第 k 格
 * 27-53 背包 9-35
 * 54-89 打开界面的玩家自己的背包
 * </pre>
 */
public final class BotMenu extends AbstractContainerMenu {
	public static final int BOT_SLOTS = 54;
	public static final int HEAD = 0;
	public static final int CHEST = 1;
	public static final int LEGS = 2;
	public static final int FEET = 3;
	public static final int INFO = 4;
	public static final int OFFHAND = 5;
	public static final int STATUS = 8;
	public static final int HOTBAR_START = 9;
	public static final int HOTBAR_END = 18;
	public static final int SELECT_START = 18;
	public static final int SELECT_END = 27;
	public static final int MAIN_START = 27;
	public static final int MAIN_END = 54;

	/** 自绘界面尺寸与坐标（服务端不使用坐标，但两边保持一致）。 */
	public static final int WIDTH = 258;
	public static final int HEIGHT = 198;
	public static final int GEAR_X = 8;
	public static final int GEAR_Y = 18;
	public static final int OFFHAND_X = 8;
	public static final int OFFHAND_Y = 94;
	public static final int GRID_X = 88;
	public static final int MAIN_Y = 18;
	public static final int HOTBAR_Y = 76;
	public static final int STRIP_Y = 94;
	public static final int STRIP_H = 7;
	public static final int PLAYER_Y = 116;
	private static final int HIDDEN = -10000;

	private static final Identifier HELMET_ICON = Identifier.withDefaultNamespace("container/slot/helmet");
	private static final Identifier CHESTPLATE_ICON = Identifier.withDefaultNamespace("container/slot/chestplate");
	private static final Identifier LEGGINGS_ICON = Identifier.withDefaultNamespace("container/slot/leggings");
	private static final Identifier BOOTS_ICON = Identifier.withDefaultNamespace("container/slot/boots");
	private static final Identifier SHIELD_ICON = Identifier.withDefaultNamespace("container/slot/shield");

	private final Predicate<Player> validity;
	private final IntConsumer selector;

	private BotMenu(int containerId, Inventory viewer, Container bot, LivingEntity owner, Predicate<Player> validity, IntConsumer selector, boolean customView) {
		super(MenuType.GENERIC_9x6, containerId);
		checkContainerSize(bot, BOT_SLOTS);
		this.validity = validity;
		this.selector = selector;

		this.addSlot(new GearSlot(bot, HEAD, GEAR_X, GEAR_Y, EquipmentSlot.HEAD, HELMET_ICON, owner));
		this.addSlot(new GearSlot(bot, CHEST, GEAR_X, GEAR_Y + 18, EquipmentSlot.CHEST, CHESTPLATE_ICON, owner));
		this.addSlot(new GearSlot(bot, LEGS, GEAR_X, GEAR_Y + 36, EquipmentSlot.LEGS, LEGGINGS_ICON, owner));
		this.addSlot(new GearSlot(bot, FEET, GEAR_X, GEAR_Y + 54, EquipmentSlot.FEET, BOOTS_ICON, owner));
		this.addSlot(new FixedSlot(bot, INFO, customView));
		this.addSlot(new OffhandSlot(bot, OFFHAND, OFFHAND_X, OFFHAND_Y, owner));
		this.addSlot(new FixedSlot(bot, 6, customView));
		this.addSlot(new FixedSlot(bot, 7, customView));
		this.addSlot(new FixedSlot(bot, STATUS, customView));
		for (int k = 0; k < 9; k++) {
			this.addSlot(new Slot(bot, HOTBAR_START + k, GRID_X + k * 18, HOTBAR_Y));
		}
		for (int k = 0; k < 9; k++) {
			this.addSlot(new FixedSlot(bot, SELECT_START + k, customView));
		}
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				this.addSlot(new Slot(bot, MAIN_START + row * 9 + col, GRID_X + col * 18, MAIN_Y + row * 18));
			}
		}
		this.addStandardInventorySlots(viewer, GRID_X, PLAYER_Y);
	}

	/** 服务端：bot 是真实背包的映射视图。 */
	public static BotMenu server(int containerId, Inventory viewer, Container botView, LivingEntity bot, Predicate<Player> validity, IntConsumer selector) {
		return new BotMenu(containerId, viewer, botView, bot, validity, selector, false);
	}

	/** 客户端自绘界面：内容由服务端同步。 */
	public static BotMenu client(int containerId, Inventory viewer) {
		return new BotMenu(containerId, viewer, new SimpleContainer(BOT_SLOTS), null, p -> true, k -> {
		}, true);
	}

	public static boolean isFixed(int index) {
		return index == INFO || index == 6 || index == 7 || index == STATUS || (index >= SELECT_START && index < SELECT_END);
	}

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (slotId >= SELECT_START && slotId < SELECT_END) {
			if (input == ContainerInput.PICKUP) {
				this.selector.accept(slotId - SELECT_START);
			}
			return;
		}
		if (slotId >= 0 && slotId < BOT_SLOTS && isFixed(slotId)) {
			return;
		}
		super.clicked(slotId, button, input, player);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		if (index < 0 || index >= this.slots.size() || (index < BOT_SLOTS && isFixed(index))) {
			return ItemStack.EMPTY;
		}
		Slot slot = this.slots.get(index);
		if (!slot.hasItem() || !slot.mayPickup(player)) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getItem();
		ItemStack original = stack.copy();
		if (index < BOT_SLOTS) {
			if (!this.moveItemStackTo(stack, BOT_SLOTS, this.slots.size(), true)) {
				return ItemStack.EMPTY;
			}
		} else {
			boolean moved = false;
			int gear = gearIndexFor(stack);
			if (gear >= 0 && !this.slots.get(gear).hasItem() && this.slots.get(gear).mayPlace(stack)) {
				moved = this.moveItemStackTo(stack, gear, gear + 1, false);
			}
			if (!stack.isEmpty()) {
				moved |= this.moveItemStackTo(stack, HOTBAR_START, HOTBAR_END, false);
			}
			if (!stack.isEmpty()) {
				moved |= this.moveItemStackTo(stack, MAIN_START, MAIN_END, false);
			}
			if (!moved) {
				return ItemStack.EMPTY;
			}
		}
		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY, original);
		} else {
			slot.setChanged();
		}
		if (stack.getCount() == original.getCount()) {
			return ItemStack.EMPTY;
		}
		slot.onTake(player, stack);
		return original;
	}

	private static int gearIndexFor(ItemStack stack) {
		Equippable eq = stack.get(DataComponents.EQUIPPABLE);
		if (eq == null) {
			return -1;
		}
		return switch (eq.slot()) {
			case HEAD -> HEAD;
			case CHEST -> CHEST;
			case LEGS -> LEGS;
			case FEET -> FEET;
			default -> -1;
		};
	}

	@Override
	public boolean canTakeItemForPickAll(ItemStack carried, Slot slot) {
		return !(slot instanceof FixedSlot) && super.canTakeItemForPickAll(carried, slot);
	}

	@Override
	public boolean canDragTo(Slot slot) {
		return !(slot instanceof FixedSlot) && super.canDragTo(slot);
	}

	@Override
	public boolean stillValid(Player player) {
		return this.validity.test(player);
	}

	/** 状态格 CUSTOM_DATA 里的键：服务端写入，客户端自绘界面读取。 */
	public static final class StatusKeys {
		public static final String HP = "numen_public_hp";
		public static final String MAX_HP = "numen_public_max_hp";
		public static final String FOOD = "numen_public_food";
		public static final String ARMOR = "numen_public_armor";
		public static final String SELECTED = "numen_public_selected";

		private StatusKeys() {
		}
	}

	/** 说明、装饰、状态和选择行：不能放、不能拿；自绘界面里隐藏。 */
	static final class FixedSlot extends Slot {
		private final boolean hidden;

		FixedSlot(Container container, int index, boolean hidden) {
			super(container, index, hidden ? HIDDEN : 0, hidden ? HIDDEN : 0);
			this.hidden = hidden;
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return false;
		}

		@Override
		public boolean mayPickup(Player player) {
			return false;
		}

		@Override
		public boolean isActive() {
			return !this.hidden;
		}

		@Override
		public boolean isHighlightable() {
			return false;
		}
	}

	/** 盔甲格：只收对应部位、每格 1 个、绑定诅咒取不下来（规则与原版玩家背包一致）。 */
	static final class GearSlot extends Slot {
		private final EquipmentSlot part;
		private final Identifier icon;
		private final LivingEntity owner;

		GearSlot(Container container, int index, int x, int y, EquipmentSlot part, Identifier icon, LivingEntity owner) {
			super(container, index, x, y);
			this.part = part;
			this.icon = icon;
			this.owner = owner;
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			if (this.owner != null) {
				return this.owner.isEquippableInSlot(stack, this.part);
			}
			Equippable eq = stack.get(DataComponents.EQUIPPABLE);
			return eq != null && eq.slot() == this.part;
		}

		@Override
		public boolean mayPickup(Player player) {
			ItemStack worn = this.getItem();
			if (!worn.isEmpty() && !player.isCreative() && EnchantmentHelper.has(worn, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) {
				return false;
			}
			return super.mayPickup(player);
		}

		@Override
		public int getMaxStackSize() {
			return 1;
		}

		@Override
		public void setByPlayer(ItemStack stack, ItemStack previous) {
			if (this.owner != null) {
				this.owner.onEquipItem(this.part, previous, stack);
			}
			super.setByPlayer(stack, previous);
		}

		@Override
		public Identifier getNoItemIcon() {
			return this.icon;
		}
	}

	static final class OffhandSlot extends Slot {
		private final LivingEntity owner;

		OffhandSlot(Container container, int index, int x, int y, LivingEntity owner) {
			super(container, index, x, y);
			this.owner = owner;
		}

		@Override
		public void setByPlayer(ItemStack stack, ItemStack previous) {
			if (this.owner != null) {
				this.owner.onEquipItem(EquipmentSlot.OFFHAND, previous, stack);
			}
			super.setByPlayer(stack, previous);
		}

		@Override
		public Identifier getNoItemIcon() {
			return SHIELD_ICON;
		}
	}
}
