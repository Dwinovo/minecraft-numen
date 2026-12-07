package com.dwinovo.numen.api.publicbot.client;

import com.dwinovo.numen.api.publicbot.BotMenu;
import com.dwinovo.numen.api.publicbot.OpenBotInventoryPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 服务端先发 {@link OpenBotInventoryPayload}，再打开一个 6 行箱子界面。
 * 客户端记下“下一个箱子界面是 bot 背包”，在 MenuScreens.create 时换成 {@link BotInventoryScreen}。
 */
public final class BotInventoryClient {
	private static final long EXPIRE_MS = 3000;

	private static int pendingEntity = -1;
	private static String pendingTitle = "";
	private static long pendingAt;

	private BotInventoryClient() {
	}

	public static void expect(OpenBotInventoryPayload payload, Minecraft mc) {
		if (payload.entityId() < 0) {
			pendingEntity = -1;
			return;
		}
		// 兜底：万一箱子界面先到，就地替换并接过已同步的内容
		if (mc.player != null && mc.player.containerMenu instanceof ChestMenu chest && chest.getRowCount() == 6
			&& mc.gui.screen() instanceof ContainerScreen screen && screen.getTitle().getString().equals(payload.title())) {
			BotMenu menu = BotMenu.client(chest.containerId, mc.player.getInventory());
			List<ItemStack> items = new ArrayList<>(chest.slots.size());
			for (Slot s : chest.slots) {
				items.add(s.getItem().copy());
			}
			menu.initializeContents(chest.getStateId(), items, chest.getCarried().copy());
			show(mc, menu, screen.getTitle(), payload.entityId());
			pendingEntity = -1;
			return;
		}
		pendingEntity = payload.entityId();
		pendingTitle = payload.title();
		pendingAt = System.currentTimeMillis();
	}

	/** 由 MenuScreensMixin 调用；返回 true 表示已接管，原版箱子界面不再创建。 */
	public static boolean open(Minecraft mc, int containerId, Component title) {
		if (pendingEntity < 0) {
			return false;
		}
		int entity = pendingEntity;
		pendingEntity = -1;
		if (mc.player == null || System.currentTimeMillis() - pendingAt > EXPIRE_MS || !title.getString().equals(pendingTitle)) {
			return false;
		}
		show(mc, BotMenu.client(containerId, mc.player.getInventory()), title, entity);
		return true;
	}

	private static void show(Minecraft mc, BotMenu menu, Component title, int entityId) {
		BotInventoryScreen screen = new BotInventoryScreen(menu, mc.player.getInventory(), title, entityId);
		mc.player.containerMenu = menu;
		mc.gui.setScreen(screen);
	}
}
