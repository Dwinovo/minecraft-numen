package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.NumenPlayer;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import com.dwinovo.numen.api.network.NumenNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

/**
 * 右键公共 AI 打开它的完整背包：36 格背包 + 4 个盔甲格 + 副手，并可切换主手拿哪一格。
 * 这里是服务端：把 {@link BotMenu} 的 54 个格子映射到 bot 真实的 {@link Inventory}。
 */
public final class BotInventory implements Container {

	/** 右键打开背包、以及界面保持打开的最大距离(格)。 */
	private static final double OPEN_DISTANCE = 8.0;
	/** BotMenu 格子 → 原版 Inventory 下标；-1 表示说明/装饰/状态/选择行这类虚拟格。 */
	private static final int[] MAPPING = new int[BotMenu.BOT_SLOTS];

	static {
		java.util.Arrays.fill(MAPPING, -1);
		MAPPING[BotMenu.HEAD] = 39;
		MAPPING[BotMenu.CHEST] = 38;
		MAPPING[BotMenu.LEGS] = 37;
		MAPPING[BotMenu.FEET] = 36;
		MAPPING[BotMenu.OFFHAND] = Inventory.SLOT_OFFHAND;
		for (int k = 0; k < 9; k++) {
			MAPPING[BotMenu.HOTBAR_START + k] = k;
		}
		for (int k = 0; k < 27; k++) {
			MAPPING[BotMenu.MAIN_START + k] = 9 + k;
		}
	}

	private final NumenPlayer bot;
	private final ItemStack filler;
	private final ItemStack info;
	private String statusKey = "";
	private ItemStack status = ItemStack.EMPTY;
	private int selectKey = -1;
	private final ItemStack[] selectors = new ItemStack[9];

	private BotInventory(NumenPlayer bot) {
		this.bot = bot;
		this.filler = named(pane(DyeColor.BLACK), " ", List.of());
		this.info = named(Items.BOOK, "说明（装上 numen-public 客户端可看自绘界面）", List.of(
			"第 1 行：头盔 胸甲 护腿 靴子 · 说明 · 副手 · · 状态",
			"第 2 行：快捷栏，绿色箭头指着的那格就是主手",
			"第 3 行：点哪一格，bot 就改拿它正上方那格",
			"第 4-6 行：背包"));
	}

	public static InteractionResult onUse(Player player, Level level, InteractionHand hand, Entity target) {
		if (!(target instanceof NumenPlayer bot) || !PublicBot.is(bot)) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer viewer) || viewer instanceof NumenPlayer) {
			return InteractionResult.PASS;
		}
		if (bot.isDeadOrDying() || bot.isRemoved()) {
			return InteractionResult.PASS;
		}
		double max = OPEN_DISTANCE;
		if (viewer.distanceToSqr(bot) > max * max) {
			return InteractionResult.PASS;
		}
		open(viewer, bot);
		return InteractionResult.SUCCESS;
	}

	public static void open(ServerPlayer viewer, NumenPlayer bot) {
		BotInventory view = new BotInventory(bot);
		String title = bot.getName().getString() + " 的背包";
		boolean custom = com.dwinovo.numen.api.brain.Presence.hasClient(viewer.getUUID());
		if (custom) {
			// 先告诉客户端“下一个箱子界面是 bot 背包”，客户端换成自绘界面
			NumenNetwork.sendToPlayer(viewer, new OpenBotInventoryPayload(bot.getId(), title));
		}
		OptionalInt opened = viewer.openMenu(new SimpleMenuProvider(
			(syncId, playerInv, p) -> BotMenu.server(syncId, playerInv, view, bot, view::stillValid, view::select),
			Component.literal(title)
		));
		if (opened.isEmpty() && custom) {
			NumenNetwork.sendToPlayer(viewer, OpenBotInventoryPayload.CANCEL);
		}
		com.dwinovo.numen.api.Constants.LOG.info("[numen-public] {} 打开了 {} 的背包（{}）", viewer.getGameProfile().name(), bot.getName().getString(),
			custom ? "自绘界面" : "箱子界面");
	}

	private Inventory inv() {
		return this.bot.getInventory();
	}

	private void select(int hotbar) {
		if (hotbar >= 0 && hotbar < Inventory.getSelectionSize() && this.inv().getSelectedSlot() != hotbar) {
			this.inv().setSelectedSlot(hotbar);
			this.inv().setChanged();
		}
	}

	@Override
	public int getContainerSize() {
		return BotMenu.BOT_SLOTS;
	}

	@Override
	public boolean isEmpty() {
		for (int i = 0; i < BotMenu.BOT_SLOTS; i++) {
			if (MAPPING[i] >= 0 && !this.inv().getItem(MAPPING[i]).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	@Override
	public ItemStack getItem(int slot) {
		if (slot < 0 || slot >= BotMenu.BOT_SLOTS) {
			return ItemStack.EMPTY;
		}
		int mapped = MAPPING[slot];
		if (mapped >= 0) {
			return this.inv().getItem(mapped);
		}
		if (slot == BotMenu.INFO) {
			return this.info;
		}
		if (slot == BotMenu.STATUS) {
			return this.status();
		}
		if (slot >= BotMenu.SELECT_START && slot < BotMenu.SELECT_END) {
			return this.selector(slot - BotMenu.SELECT_START);
		}
		return this.filler;
	}

	@Override
	public ItemStack removeItem(int slot, int amount) {
		int mapped = slot >= 0 && slot < BotMenu.BOT_SLOTS ? MAPPING[slot] : -1;
		return mapped >= 0 ? this.inv().removeItem(mapped, amount) : ItemStack.EMPTY;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		int mapped = slot >= 0 && slot < BotMenu.BOT_SLOTS ? MAPPING[slot] : -1;
		return mapped >= 0 ? this.inv().removeItemNoUpdate(mapped) : ItemStack.EMPTY;
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		int mapped = slot >= 0 && slot < BotMenu.BOT_SLOTS ? MAPPING[slot] : -1;
		if (mapped >= 0) {
			this.inv().setItem(mapped, stack);
		}
	}

	@Override
	public void setChanged() {
		this.inv().setChanged();
	}

	@Override
	public boolean stillValid(Player player) {
		if (this.bot.isRemoved() || this.bot.isDeadOrDying() || player.level() != this.bot.level()) {
			return false;
		}
		// 死亡重生后 numen 会换一个新的身体对象，旧界面必须关掉
		if (NumenPlayer.findByUuid(this.bot.level().getServer(), this.bot.getUUID()) != this.bot) {
			return false;
		}
		double max = OPEN_DISTANCE + 2.0;
		return player.distanceToSqr(this.bot) <= max * max;
	}

	@Override
	public void clearContent() {
		// 不允许通过容器接口清空 bot 的背包
	}

	/** 状态格：给箱子界面看的说明文字 + 给自绘界面读的结构化数据。只在数值变化时换新对象，避免每 tick 发包。 */
	private ItemStack status() {
		int hp = (int) Math.ceil(this.bot.getHealth());
		int maxHp = Math.round(this.bot.getMaxHealth());
		int food = this.bot.getFoodData().getFoodLevel();
		int armor = this.bot.getArmorValue();
		int sel = this.inv().getSelectedSlot();
		String key = hp + "/" + maxHp + "/" + food + "/" + armor + "/" + sel;
		if (!key.equals(this.statusKey)) {
			this.statusKey = key;
			ItemStack s = named(Items.PAPER, this.bot.getName().getString() + " 的状态", List.of(
				"生命 " + hp + " / " + maxHp,
				"饥饿 " + food + " / 20",
				"护甲 " + armor,
				"主手：快捷栏第 " + (sel + 1) + " 格"));
			CompoundTag tag = new CompoundTag();
			tag.putInt(BotMenu.StatusKeys.HP, hp);
			tag.putInt(BotMenu.StatusKeys.MAX_HP, maxHp);
			tag.putInt(BotMenu.StatusKeys.FOOD, food);
			tag.putInt(BotMenu.StatusKeys.ARMOR, armor);
			tag.putInt(BotMenu.StatusKeys.SELECTED, sel);
			s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
			this.status = s;
		}
		return this.status;
	}

	private ItemStack selector(int k) {
		int sel = this.inv().getSelectedSlot();
		if (sel != this.selectKey) {
			this.selectKey = sel;
			for (int i = 0; i < 9; i++) {
				this.selectors[i] = i == sel
					? named(pane(DyeColor.LIME), "▲ 主手：正拿着上面这格", List.of())
					: named(pane(DyeColor.GRAY), "点击：让 bot 改拿上面这格", List.of());
			}
		}
		return this.selectors[k];
	}

	private static Item pane(DyeColor color) {
		return Items.STAINED_GLASS_PANE.pick(color);
	}

	private static ItemStack named(Item item, String name, List<String> lore) {
		ItemStack s = new ItemStack(item);
		s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(st -> st.withItalic(false)));
		if (!lore.isEmpty()) {
			List<Component> lines = new ArrayList<>();
			for (String l : lore) {
				lines.add(Component.literal(l).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
			}
			s.set(DataComponents.LORE, new ItemLore(lines));
		}
		return s;
	}
}
