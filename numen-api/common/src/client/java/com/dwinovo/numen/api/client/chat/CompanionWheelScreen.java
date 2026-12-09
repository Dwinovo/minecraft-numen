package com.dwinovo.numen.api.client.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.client.NumenKeys;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.agent.StatusLine;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.hud.Leaving;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.screen.chat.ContactLook;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.SafeUi;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.Wheel;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 同伴轮盘:按住轮盘键开,环上是跟每只同伴的私聊;指针朝哪个方向,那个方向上的她就被指着,松开键(或点一下)就是选她——
 * 她成为当前交互对象,快捷输入跟着打开,直接对她说话。指针留在圆心、或朝着没人的方向时松开,什么都不改;Esc 也是。
 *
 * <p>样子与动效是零件 {@link Wheel} 的事,这里只把会话翻译成环上的一位、把指针与按键接过来。轮盘按游戏的界面尺寸画(它是世界上的东西,
 * 与准星、快捷栏一个尺度)。屏幕一关主人就拿回视角与按键,淡掉的那一下交给 HUD 演完({@link Leaving})。
 * 轮盘开着的时候准星让开({@link #crosshairAlpha}):它正好压在圆盘底下。
 */
public class CompanionWheelScreen extends Screen {

    /** 选了她以后快捷输入晚这么久才冒出来:轮盘先淡掉(照原型)。 */
    private static final long TALK_DELAY_MS = 260;

    /** 准星还剩几成:轮盘开着时它让开,淡掉;关了淡回来(照原型)。 */
    private static final Tween CROSSHAIR = new Tween(1f);

    private final List<Conversation> entries;
    private final Wheel wheel = new Wheel();
    private final Frame frame = new Frame(ClientPrefs::motion);
    /** 这一帧环上的每一位,与指针指着的第几位(-1 = 谁也没指着)。 */
    private List<Wheel.Slot> slots = List.of();
    private int pointed = -1;

    public CompanionWheelScreen() {
        super(Component.translatable(Keys.WHEEL_TITLE));
        this.entries = Conversations.instance().all();
    }

    /** 准星此刻画几成:画准星的那一处每帧来问({@code MixinGuiCrosshair})。 */
    public static float crosshairAlpha() {
        long now = System.currentTimeMillis();
        boolean open = Minecraft.getInstance().screen instanceof CompanionWheelScreen;
        CROSSHAIR.to(open ? 0f : 1f, ClientPrefs.motion(Ease.T2), now);
        return CROSSHAIR.at(now);
    }

    private static boolean physicallyDown(long window, KeyMapping k) {
        if (k.isUnbound()) {
            return false;
        }
        InputConstants.Key key = InputConstants.getKey(k.saveString());
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    /**
     * 移动放行的唯一通路(由 {@code MixinKeyboardInput} 在原版采样之后
     * 调用,两个加载器同一个点):开屏期间按键系统被闸,采出来的移动
     * 意图全是零——这里按 GLFW 物理按键状态原样重建,奔跑不为选人断步,
     * 开盘前就按住的 W 也无缝接上。不碰 {@code KeyMapping} 状态,键位
     * 冲突类模组无感。鼠标视角仍锁定(被转盘征用),武器轮盘式取舍。
     */
    public static void feedMovement(net.minecraft.client.player.Input input,
                                    float sneakingSpeedMultiplier) {
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        boolean up = physicallyDown(window, mc.options.keyUp);
        boolean down = physicallyDown(window, mc.options.keyDown);
        boolean left = physicallyDown(window, mc.options.keyLeft);
        boolean right = physicallyDown(window, mc.options.keyRight);
        input.up = up;
        input.down = down;
        input.left = left;
        input.right = right;
        input.forwardImpulse = (up ? 1f : 0f) - (down ? 1f : 0f);
        input.leftImpulse = (left ? 1f : 0f) - (right ? 1f : 0f);
        input.jumping = physicallyDown(window, mc.options.keyJump);
        input.shiftKeyDown = physicallyDown(window, mc.options.keyShift);
        if (input.shiftKeyDown) {
            input.forwardImpulse *= sneakingSpeedMultiplier;
            input.leftImpulse *= sneakingSpeedMultiplier;
        }
    }

    /** 轮盘的圆心:屏幕正中,落在整单位上(整圈的环与转着的那一段才对得齐)。 */
    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        // 崩溃护栏:轮盘渲染出错直接关盘,不带走游戏
        if (!SafeUi.run("wheel-render", () -> renderInner(g, mouseX, mouseY))) {
            onClose();
        }
    }

    private void renderInner(GuiGraphics g, int mouseX, int mouseY) {
        if (entries.isEmpty()) {
            onClose();
            return;
        }
        long now = System.currentTimeMillis();
        slots = slots(now);
        pointed = Wheel.pointed(mouseX - centerX(), mouseY - centerY(), entries.size());
        frame.begin(new McDrawSurface(g, this.font), palette(), mouseX, mouseY, now);
        wheel.render(frame, slots, pointed, false, centerX(), centerY());
    }

    private static PanelPalette palette() {
        return PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
    }

    /** 环上的每一位:她的头与此刻的状态、名字、一句近况。 */
    private List<Wheel.Slot> slots(long now) {
        List<Wheel.Slot> out = new ArrayList<>(entries.size());
        for (Conversation c : entries) {
            out.add(new Wheel.Slot(c.id(), ContactLook.avatar(c, ConversationStatuses.of(c, false)),
                    c.displayName(NumenRoster.instance()::name),
                    StatusLine.of(Conversations.instance().soloOf(c), now).text()));
        }
        return out;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) pick();
        return true;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        // 按住开、松开定:轮盘键抬起就是选(对讲机手感)
        if (NumenKeys.COMPANION_WHEEL.matches(keyCode, scanCode)) {
            pick();
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    /** 选指着的那一位并对她开快捷输入;谁也没指着就只是关。 */
    private void pick() {
        if (pointed < 0 || pointed >= entries.size()) {
            onClose();
            return;
        }
        Conversation picked = entries.get(pointed);
        SelectedCompanion.set(picked);
        this.minecraft.setScreen(new CompanionChatScreen(picked, TALK_DELAY_MS));
    }

    /** 屏幕关了(选了、放弃了、被别的界面顶掉):淡掉的那一下交给 HUD 演完,指着谁停在关的那一刻。 */
    @Override
    public void removed() {
        Leaving.add((g, now) -> {
            frame.begin(new McDrawSurface(g, this.font), palette(), now);
            wheel.render(frame, slots, pointed, true, centerX(), centerY());
            return !wheel.gone(now);
        });
        super.removed();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        // 刻意留空:轮盘不压暗、不模糊世界
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
