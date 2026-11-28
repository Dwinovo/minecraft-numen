package com.laopi.numenpublic;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 右键公共 AI 打开它的 36 格背包（4×9 箱子界面，直接映射真实背包）。 */
public final class BotInventory implements Container {
	private static final int SIZE = 36;

	private final NumenPlayer bot;

	private BotInventory(NumenPlayer bot) {
		this.bot = bot;
	}

	public static InteractionResult onUse(Player player, Level level, InteractionHand hand, Entity target) {
		if (!(target instanceof NumenPlayer bot) || !PublicBot.isBot(bot)) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer viewer) || viewer instanceof NumenPlayer) {
			return InteractionResult.PASS;
		}
		if (bot.isDeadOrDying() || bot.isRemoved()) {
			return InteractionResult.PASS;
		}
		double max = PublicConfig.get().openDistance;
		if (viewer.distanceToSqr(bot) > max * max) {
			return InteractionResult.PASS;
		}
		BotInventory container = new BotInventory(bot);
		viewer.openMenu(new SimpleMenuProvider(
			(syncId, playerInv, p) -> new ChestMenu(MenuType.GENERIC_9x4, syncId, playerInv, container, 4),
			Component.literal(bot.getName().getString() + " 的背包")
		));
		NumenPublic.LOG.info("[numen-public] {} 打开了 {} 的背包", viewer.getGameProfile().name(), bot.getName().getString());
		return InteractionResult.SUCCESS;
	}

	private Inventory inv() {
		return this.bot.getInventory();
	}

	@Override
	public int getContainerSize() {
		return SIZE;
	}

	@Override
	public boolean isEmpty() {
		for (int i = 0; i < SIZE; i++) {
			if (!this.inv().getItem(i).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	@Override
	public ItemStack getItem(int slot) {
		return slot >= 0 && slot < SIZE ? this.inv().getItem(slot) : ItemStack.EMPTY;
	}

	@Override
	public ItemStack removeItem(int slot, int amount) {
		return slot >= 0 && slot < SIZE ? this.inv().removeItem(slot, amount) : ItemStack.EMPTY;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		return slot >= 0 && slot < SIZE ? this.inv().removeItemNoUpdate(slot) : ItemStack.EMPTY;
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		if (slot >= 0 && slot < SIZE) {
			this.inv().setItem(slot, stack);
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
		double max = PublicConfig.get().openDistance + 2.0;
		return player.distanceToSqr(this.bot) <= max * max;
	}

	@Override
	public void clearContent() {
		for (int i = 0; i < SIZE; i++) {
			this.inv().setItem(i, ItemStack.EMPTY);
		}
	}
}
