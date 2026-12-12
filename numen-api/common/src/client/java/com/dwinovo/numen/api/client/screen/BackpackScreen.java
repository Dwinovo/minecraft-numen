package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.agent.request.BodySnapshot;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.data.ClientNumenState;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.skin.PlayerFace;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McInput;
import com.dwinovo.numen.api.client.ui.part.SlotWindow;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.entity.BackpackMenu;
import com.dwinovo.numen.api.network.payload.BackpackOpenPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 她的背包那一屏:一个原版的容器界面,按游戏的界面尺寸画在屏幕中间(格子和主人自己背包里的一样大)。拿放、拖动、分堆、物品与它的提示
 * 都是原版容器界面的;本类只把窗画成 Numen 的样子({@link SlotWindow}),版式照 {@link BackpackMenu}。
 * 不压暗世界,开合没有过渡。主人自己关上的回到面板里她那一页;离远了被服务端关上的就只是关上。
 */
public final class BackpackScreen extends AbstractContainerScreen<BackpackMenu> implements CrosshairCover {

    /** 快捷栏上面留给它的高:窗摆得下时不盖住它。 */
    private static final int HOTBAR_CLEAR = 26;
    /** 她穿戴的格子空着时垫的那枚图标:这一格收哪个部位的。 */
    private static final Map<EquipmentSlot, String> EMPTY_WORN = Map.of(
            EquipmentSlot.HEAD, "helmet", EquipmentSlot.CHEST, "chestplate", EquipmentSlot.LEGS, "leggings",
            EquipmentSlot.FEET, "boots", EquipmentSlot.OFFHAND, "shield");

    private final UUID her;
    private final Frame frame = new Frame(ClientPrefs::motion);

    private BackpackScreen(BackpackMenu menu, Inventory own, UUID her) {
        super(menu, own, Component.translatable(Keys.PANE_BACKPACK), BackpackMenu.WIDTH, BackpackMenu.HEIGHT);
        this.her = her;
    }

    /** 服务端说她的背包为这位玩家开了:建这一边的容器(一只空的,内容随后由原版的容器同步填上),换上这一屏。 */
    public static void open(BackpackOpenPayload p) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null || !(me.level().getEntity(p.entityId()) instanceof Player body)) {
            return;
        }
        BackpackMenu menu = new BackpackMenu(p.containerId(), me.getInventory(),
                new SimpleContainer(body.getInventory().getContainerSize()), body, () -> { });
        me.containerMenu = menu;
        mc.gui.setScreen(new BackpackScreen(menu, me.getInventory(), body.getUUID()));
    }

    @Override
    protected void init() {
        super.init();
        topPos = Math.max(2, Math.min(topPos, height - HOTBAR_CLEAR - imageHeight));
    }

    @Override
    public void extractTransparentBackground(GuiGraphicsExtractor g) {
        // 不压暗:她就站在跟前
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        // 标题与标签是窗的一部分,随窗画
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        IDrawSurface s = new McDrawSurface(g, font);
        frame.begin(s, PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT), mouseX, mouseY,
                System.currentTimeMillis());
        SlotWindow.render(frame, window(), leftPos, topPos, this::onClose);
    }

    /** 各格的底:比格子里的物品大一圈。她穿戴的格子空着时垫上部位的图标;她手里拿着的那一格描一圈。 */
    private List<SlotWindow.Cell> cells() {
        int held = ClientNumenState.get(her).map(BodySnapshot::selectedSlot).orElse(-1);
        List<SlotWindow.Cell> cells = new ArrayList<>(menu.slots.size());
        for (Slot slot : menu.slots) {
            boolean worn = slot instanceof BackpackMenu.Worn;
            cells.add(new SlotWindow.Cell(slot.x - 1, slot.y - 1,
                    worn && !slot.hasItem() ? EMPTY_WORN.get(((BackpackMenu.Worn) slot).equipment()) : null,
                    !worn && menu.hers(slot) && slot.getContainerSlot() == held));
        }
        return cells;
    }

    private SlotWindow.Model window() {
        Player me = minecraft.player;
        String name = NumenRoster.instance().name(her);
        return new SlotWindow.Model(her.toString(), imageWidth, imageHeight, BackpackMenu.HEAD_Y, BackpackMenu.HEAD_H,
                CompanionFace.face(her, KnownSkins.of(her)), name == null ? "" : name, title.getString(),
                I18n.get(Keys.PANE_CLOSE), BackpackMenu.CELL, cells(), BackpackMenu.RULE_Y,
                new SlotWindow.Label(PlayerFace.of(KnownSkins.of(me.getUUID())), I18n.get(Keys.BACKPACK_YOU),
                        BackpackMenu.LABEL_Y, BackpackMenu.LABEL_H));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String tip = frame.tipAt(mouseX, mouseY);
        if (tip != null) {
            HoverTip.draw(g, new McDrawSurface(g, font), HostThemeColors.current(), font, List.of(Component.literal(tip)),
                    mouseX, mouseY, width, height);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return McInput.button(event.button()) == 0 && frame.click(event.x(), event.y()) || super.mouseClicked(event, doubleClick);
    }

    @Override
    public float crosshairAlpha() {
        return 0f;
    }

    @Override
    public void onClose() {
        super.onClose();
        NumenScreen.open(her);
    }
}
