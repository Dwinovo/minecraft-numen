package com.dwinovo.numen.api.publicbot.client;

import com.dwinovo.numen.api.publicbot.BotMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.component.CustomData;

/**
 * 公共 AI 背包的自绘界面。
 *
 * <pre>
 * ┌─────────────┬────────────────────────────┐
 * │ 盔甲 │ 3D 预览 │  背包 27 格                 │
 * │ ×4   │         │                            │
 * │ 副手         │  快捷栏 9 格（绿框 = 主手）  │
 * │ ❤ 🍗 🛡 状态 │  ▬ 选择条：点一下切换主手    │
 * │              │  物品栏（自己的 36 格）      │
 * └─────────────┴────────────────────────────┘
 * </pre>
 */
public final class BotInventoryScreen extends AbstractContainerScreen<BotMenu> {
	private static final Identifier SLOT = Identifier.withDefaultNamespace("container/slot");
	private static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
	private static final Identifier FOOD = Identifier.withDefaultNamespace("hud/food_full");
	private static final Identifier ARMOR = Identifier.withDefaultNamespace("hud/armor_full");
	private static final int TEXT = 0xFF404040;
	private static final int HAND = 0xFF4CD964;
	private static final int[] GEAR_INDEXES = {BotMenu.HEAD, BotMenu.CHEST, BotMenu.LEGS, BotMenu.FEET, BotMenu.OFFHAND};
	private static final String[] GEAR_NAMES = {"头盔", "胸甲", "护腿", "靴子", "副手"};

	private final int entityId;

	public BotInventoryScreen(BotMenu menu, Inventory playerInventory, Component title, int entityId) {
		super(menu, playerInventory, title, BotMenu.WIDTH, BotMenu.HEIGHT);
		this.entityId = entityId;
		this.titleLabelX = 8;
		this.titleLabelY = 6;
		this.inventoryLabelX = BotMenu.GRID_X;
		this.inventoryLabelY = BotMenu.PLAYER_Y - 10;
	}

	private CompoundTag status() {
		CustomData data = this.menu.getSlot(BotMenu.STATUS).getItem().get(DataComponents.CUSTOM_DATA);
		return data == null ? new CompoundTag() : data.copyTag();
	}

	private int selected() {
		return this.status().getIntOr(BotMenu.StatusKeys.SELECTED, -1);
	}

	private LivingEntity bot() {
		if (this.minecraft == null || this.minecraft.level == null) {
			return null;
		}
		Entity e = this.minecraft.level.getEntity(this.entityId);
		return e instanceof LivingEntity living ? living : null;
	}

	private int stripAt(double mouseX, double mouseY) {
		int y = this.topPos + BotMenu.STRIP_Y;
		if (mouseY < y || mouseY >= y + BotMenu.STRIP_H) {
			return -1;
		}
		for (int k = 0; k < 9; k++) {
			int x = this.leftPos + BotMenu.GRID_X + k * 18;
			if (mouseX >= x && mouseX < x + 16) {
				return k;
			}
		}
		return -1;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractBackground(g, mouseX, mouseY, delta);
		int l = this.leftPos;
		int t = this.topPos;
		panel(g, l, t, this.imageWidth, this.imageHeight);
		// 左右分栏
		g.fill(l + 83, t + 4, l + 84, t + this.imageHeight - 4, 0xFF8B8B8B);
		g.fill(l + 84, t + 4, l + 85, t + this.imageHeight - 4, 0xFFFFFFFF);
		recessed(g, l + 25, t + 17, 54, 74);

		int sel = this.selected();
		if (sel >= 0 && sel < 9) {
			int hx = l + BotMenu.GRID_X + sel * 18;
			int hy = t + BotMenu.HOTBAR_Y;
			g.fill(hx - 2, hy - 2, hx + 18, hy + 18, HAND);
		}
		for (Slot s : this.menu.slots) {
			if (s.isActive()) {
				g.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT, l + s.x - 1, t + s.y - 1, 18, 18);
			}
		}

		int hover = this.stripAt(mouseX, mouseY);
		for (int k = 0; k < 9; k++) {
			int x = l + BotMenu.GRID_X + k * 18;
			int y = t + BotMenu.STRIP_Y;
			int color = k == sel ? HAND : (k == hover ? 0xFFB0B0B0 : 0xFF7A7A7A);
			g.fill(x, y + 2, x + 16, y + BotMenu.STRIP_H, color);
		}

		LivingEntity bot = this.bot();
		if (bot != null) {
			InventoryScreen.extractEntityInInventoryFollowsMouse(g, l + 26, t + 18, l + 78, t + 90, 30, 0.0625F, mouseX, mouseY, bot);
		}
	}

	@Override
	protected void extractLabels(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.text(this.font, this.title, this.titleLabelX, this.titleLabelY, TEXT, false);
		g.text(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, TEXT, false);
		g.text(this.font, "副手", BotMenu.OFFHAND_X + 20, BotMenu.OFFHAND_Y + 5, TEXT, false);

		CompoundTag st = this.status();
		int hp = st.getIntOr(BotMenu.StatusKeys.HP, -1);
		int maxHp = st.getIntOr(BotMenu.StatusKeys.MAX_HP, -1);
		int food = st.getIntOr(BotMenu.StatusKeys.FOOD, -1);
		int armor = st.getIntOr(BotMenu.StatusKeys.ARMOR, -1);
		int y = BotMenu.OFFHAND_Y + 22;
		g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART, 8, y, 9, 9);
		g.text(this.font, hp < 0 ? "?" : hp + "/" + maxHp, 20, y + 1, TEXT, false);
		g.blitSprite(RenderPipelines.GUI_TEXTURED, FOOD, 8, y + 12, 9, 9);
		g.text(this.font, food < 0 ? "?" : food + "/20", 20, y + 13, TEXT, false);
		g.blitSprite(RenderPipelines.GUI_TEXTURED, ARMOR, 8, y + 24, 9, 9);
		g.text(this.font, armor < 0 ? "?" : String.valueOf(armor), 20, y + 25, TEXT, false);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		int k = this.stripAt(mouseX, mouseY);
		if (k >= 0) {
			g.setTooltipForNextFrame(this.font,
				Component.literal(k == this.selected() ? "主手：正拿着快捷栏第 " + (k + 1) + " 格" : "点击：让 bot 改拿快捷栏第 " + (k + 1) + " 格"),
				mouseX, mouseY);
			return;
		}
		Slot hovered = this.hoveredSlot;
		if (hovered != null && !hovered.hasItem() && this.menu.getCarried().isEmpty()) {
			for (int i = 0; i < GEAR_INDEXES.length; i++) {
				if (hovered.index == GEAR_INDEXES[i]) {
					g.setTooltipForNextFrame(this.font, Component.literal(GEAR_NAMES[i]), mouseX, mouseY);
					return;
				}
			}
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		int k = this.stripAt(event.x(), event.y());
		if (k >= 0 && event.button() == 0 && this.minecraft != null && this.minecraft.gameMode != null && this.minecraft.player != null) {
			this.minecraft.gameMode.handleContainerInput(this.menu.containerId, BotMenu.SELECT_START + k, 0, ContainerInput.PICKUP, this.minecraft.player);
			return true;
		}
		return super.mouseClicked(event, doubled);
	}

	private static void panel(GuiGraphicsExtractor g, int left, int top, int width, int height) {
		int right = left + width;
		int bottom = top + height;
		g.fill(left, top, right, bottom, 0xFFC6C6C6);
		g.fill(left, top, right, top + 1, 0xFFFFFFFF);
		g.fill(left, top, left + 1, bottom, 0xFFFFFFFF);
		g.fill(left + 1, top + 1, right - 1, top + 2, 0xFFEFEFEF);
		g.fill(left + 1, top + 1, left + 2, bottom - 1, 0xFFEFEFEF);
		g.fill(right - 2, top + 1, right - 1, bottom - 1, 0xFF8B8B8B);
		g.fill(left + 1, bottom - 2, right - 1, bottom - 1, 0xFF8B8B8B);
		g.fill(right - 1, top, right, bottom, 0xFF555555);
		g.fill(left, bottom - 1, right, bottom, 0xFF555555);
	}

	private static void recessed(GuiGraphicsExtractor g, int left, int top, int width, int height) {
		int right = left + width;
		int bottom = top + height;
		g.fill(left, top, right, bottom, 0xFF5D5D59);
		g.fill(left + 1, top + 1, right - 1, bottom - 1, 0xFF8B8B8B);
		g.fill(left + 2, top + 2, right - 2, bottom - 2, 0xFF2E2E33);
	}
}
