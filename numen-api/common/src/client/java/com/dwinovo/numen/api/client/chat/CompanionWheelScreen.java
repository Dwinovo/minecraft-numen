package com.dwinovo.numen.api.client.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.client.NumenKeys;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.agent.StatusLine;
import com.dwinovo.numen.api.client.data.ClientPrefs;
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
import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 同伴轮盘:按住轮盘键开,环上是跟每只同伴的私聊。一开指着的就是当前交互对象;指针朝哪个方向,那个方向上的她就被指着,
 * 按着键滚滚轮是一位一位地换(见 {@link Wheel.Aim});松开键(或点一下)就是选指着的那一位——她成为当前交互对象,轮盘关掉,
 * 别的什么都不开。Esc 是不选就关。
 *
 * <p>样子与动效是零件 {@link Wheel} 的事,这里只把会话翻译成环上的一位、把指针、滚轮与按键接过来。轮盘按游戏的界面尺寸画(它是世界上的东西,
 * 与准星、快捷栏一个尺度)。关没有过渡:屏幕一关轮盘就没了,主人立刻拿回视角、按键与干净的画面。
 * 轮盘开着的时候准星让开({@link #crosshairAlpha}):它正好压在圆盘底下。
 */
public class CompanionWheelScreen extends Screen {

    /** 准星还剩几成:轮盘开着时它让开,跟着轮盘的淡入淡掉;轮盘一关它立刻回来。 */
    private static final Tween CROSSHAIR = new Tween(1f);

    private final List<Conversation> entries;
    private final Wheel wheel = new Wheel();
    private final Wheel.Aim aim;
    private final Frame frame = new Frame(ClientPrefs::motion);
    /** 这一帧指着第几位(-1 = 谁也没指着)。 */
    private int pointed;

    public CompanionWheelScreen() {
        super(Component.translatable(Keys.WHEEL_TITLE));
        this.entries = Conversations.instance().all();
        this.pointed = indexOf(SelectedCompanion.get());
        this.aim = new Wheel.Aim(pointed);
    }

    /** 这个会话在环上是第几位;不在环上(或没有)是 -1。 */
    private int indexOf(Conversation conversation) {
        for (int i = 0; conversation != null && i < entries.size(); i++) {
            if (entries.get(i).id().equals(conversation.id())) return i;
        }
        return -1;
    }

    /** 准星此刻画几成:画准星的那一处每帧来问({@code MixinHudCrosshair})。 */
    public static float crosshairAlpha() {
        if (!(Minecraft.getInstance().gui.screen() instanceof CompanionWheelScreen)) {
            CROSSHAIR.snap(1f);
            return 1f;
        }
        long now = System.currentTimeMillis();
        CROSSHAIR.to(0f, ClientPrefs.motion(Ease.T2), now);
        return CROSSHAIR.at(now);
    }

    private static boolean physicallyDown(Window window, KeyMapping k) {
        if (k.isUnbound()) {
            return false;
        }
        InputConstants.Key key = InputConstants.getKey(k.saveString());
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window.handle(), key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    /**
     * 移动放行的唯一通路(由 {@code MixinKeyboardInput} 在原版采样之后
     * 调用,两个加载器同一个点):开屏期间按键系统被闸,采出来的移动
     * 意图全是零——这里按 GLFW 物理按键状态原样重建,奔跑不为选人断步,
     * 开盘前就按住的 W 也无缝接上。不碰 {@code KeyMapping} 状态,键位
     * 冲突类模组无感。鼠标视角仍锁定(被转盘征用),武器轮盘式取舍。
     *
     * <p>按键意图是一条不可变的 {@code Input} 记录,整条重建;潜行减速由 {@code LocalPlayer.aiStep}
     * 在 {@code input.tick()} 之后自己乘,这里不施加。疾跑位沿用原版本 tick 采到的值(疾跑键随开屏失活,
     * 已在跑的状态靠移动意图不断档保住)。
     *
     * <p>移动意图是 {@code ClientInput} 里一个受保护的 {@code moveVector}:这里只算出它(左右、前后各取 ±1/0,
     * 再 {@code normalized()},斜走不比直走快,与原版采样同一算法),由 {@code MixinKeyboardInput} 写回。
     */
    public static net.minecraft.world.phys.Vec2 feedMovement(net.minecraft.client.player.ClientInput input) {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        boolean up = physicallyDown(window, mc.options.keyUp);
        boolean down = physicallyDown(window, mc.options.keyDown);
        boolean left = physicallyDown(window, mc.options.keyLeft);
        boolean right = physicallyDown(window, mc.options.keyRight);
        boolean jump = physicallyDown(window, mc.options.keyJump);
        boolean shift = physicallyDown(window, mc.options.keyShift);
        input.keyPresses = new net.minecraft.world.entity.player.Input(
                up, down, left, right, jump, shift, input.keyPresses.sprint());
        float forward = (up ? 1f : 0f) - (down ? 1f : 0f);
        float strafe = (left ? 1f : 0f) - (right ? 1f : 0f);
        return new net.minecraft.world.phys.Vec2(strafe, forward).normalized();
    }

    /** 轮盘的圆心:屏幕正中,落在整单位上(整圈的环与转着的那一段才对得齐)。 */
    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        // 崩溃护栏:轮盘渲染出错直接关盘,不带走游戏
        if (!SafeUi.run("wheel-render", () -> renderInner(g, mouseX, mouseY))) {
            onClose();
        }
    }

    private void renderInner(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (entries.isEmpty()) {
            onClose();
            return;
        }
        long now = System.currentTimeMillis();
        pointed = aim.pointed(mouseX - centerX(), mouseY - centerY(), entries.size());
        frame.begin(new McDrawSurface(g, this.font), palette(), mouseX, mouseY, now);
        wheel.render(frame, slots(now), pointed, centerX(), centerY());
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
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) pick();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        aim.scroll(scrollY, mouseX - centerX(), mouseY - centerY(), entries.size());
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        // 按住开、松开定:轮盘键抬起就是选(对讲机手感)
        if (NumenKeys.COMPANION_WHEEL.matches(event)) {
            pick();
            return true;
        }
        return super.keyReleased(event);
    }

    /** 选指着的那一位,然后关;谁也没指着就只是关。 */
    private void pick() {
        if (pointed >= 0 && pointed < entries.size()) SelectedCompanion.set(entries.get(pointed));
        onClose();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        // 刻意留空:轮盘不压暗、不模糊世界
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
