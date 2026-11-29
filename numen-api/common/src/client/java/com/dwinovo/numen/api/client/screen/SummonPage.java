package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.SetupDraft.Item;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.skin.SkinChoices;
import com.dwinovo.numen.api.client.skin.SkinTextures;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 召唤页,照原型的 Summon:页头"聊天 › 新同伴",左边一列(预览与皮肤格),右边一列(名字、人设、大脑),底下一枚"召唤"。
 * 它是整页(像设置页那样从右边推进来),不是居中的卡:没有暗幕。每一项有哪些选项、各叫什么、默认是什么、哪些改过,
 * 都在 {@link SetupRows} 里定,值记在 {@link SetupDraft}——这里只管摆。名字是唯一必填的,校验错误写在名字框下面。
 * 人设是一列单选;模型配置、声线、模式是"大脑"那一组的行,点一行在它下面弹出可选的几项。皮肤格点一下穿上那张(她到达后由这台电脑穿上),
 * 最后一格"+"去选皮肤卡。
 */
public final class SummonPage {

    /** 提交面:选择由页收集,发包与开别的卡留在宿主。 */
    public interface Host {
        void onCreate(String name, SummonSetup setup, Map<com.dwinovo.numen.api.mind.Slot, String> bindings,
                      SkinChoices.Pick skin);

        void onCancel();

        /** 与服务端模式门同一判据:有 gamemode 权限或主人本人在创造。 */
        boolean canChooseMode();

        /** 开选皮肤卡;选定或取消后回到这一页,草稿还在。 */
        void openSkins();
    }

    private static final int LEFT_W = 126;
    private static final int STAGE_H = 116;
    private static final int CHIP = 16;
    private static final int NAME_H = 20;
    private static final int FOOT_H = 37;
    private static final int MENU_ROW = 18;

    private final Host host;
    private final SetupRows rows;
    /** 这一页的交互上下文:页头、行、主按钮登记的可点处与它们的悬停过渡。 */
    private final com.dwinovo.numen.api.client.ui.frame.Frame frame = new com.dwinovo.numen.api.client.ui.frame.Frame(com.dwinovo.numen.api.client.data.ClientPrefs::motion);
    private final UiRoot ui = new UiRoot();
    private TextField nameField;
    private String name = "";
    private String error = "";
    private float scroll;
    private float scrollMax;
    /** 开着的选项菜单:对着哪一项、锚在哪个矩形、各项的值与名字;没开是 null。 */
    private Item menuItem;
    private int[] menuAnchor;
    private List<Object> menuValues = List.of();
    private List<String> menuNames = List.of();
    private final Tween menuT = new Tween(0f);
    private List<SkinChoices.Choice> skins = List.of();
    private int bodyTop, bodyBottom, listLeft;

    public SummonPage(Host host) {
        this.host = host;
        this.rows = new SetupRows(SetupRows.Context.SUMMON, host::canChooseMode);
        Minecraft mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        ui.setInputFactory(McTextInput.factory());
        nameField = ui.add(new TextField("", v -> {
            name = v;
            error = "";
        }).bare(true));
    }

    /** 每次打开召唤流程:名字空着,配置回到默认。 */
    public void reset() {
        name = "";
        error = "";
        scroll = 0f;
        menuItem = null;
        menuT.snap(0f);
        nameField.setValue("");
        rows.reset(SetupDraft.summonDefaults());
        rows.bindViewer();
        skins = SkinChoices.mine().stream().filter(SkinChoices.Choice::usable).limit(4).toList();
        ui.requestFocus(nameField);
    }

    /** 草稿里的名字(选皮肤卡的标题用)。 */
    String draftName() {
        return name;
    }

    /** 草稿(选皮肤卡把选定的皮肤写进来)。 */
    SetupDraft draft() {
        return rows.draft();
    }

    /** 名字框在接字。 */
    public boolean typing() {
        return nameField.isFocused();
    }

    // ---- 画 ----

    /** 整页画在 {@code (x, y)} 起的 {@code w × h} 里(面板的大小);{@code now} 是帧时间。 */
    public void render(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, long now) {
        chipHits.clear();
        chipRuns.clear();
        mouseXY[0] = mouseX;
        mouseXY[1] = mouseY;
        var s = new McDrawSurface(g, Minecraft.getInstance().font);
        PanelPalette pal = PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
        float hp = 1f / VectorTextures.unit();
        boolean menuOpen = menuItem != null;
        menuT.to(menuOpen ? 1f : 0f, ClientPrefs.motion(Ease.T2), now);
        // 菜单开着时页上的东西不接指针
        if (menuOpen) frame.begin(s, pal, now);
        else frame.begin(s, pal, mouseX, mouseY, now);
        PageKit.pageBody(s, pal, x, y, w, h);
        PageKit.phead(frame, x, y, w, I18n.get("numen.tab.chat"), I18n.get(ModLanguageData.Keys.SIDE_NEW_COMPANION), host::onCancel);

        bodyTop = y + PageKit.HEAD_H;
        bodyBottom = y + h - FOOT_H;
        // 左列:s1 底、右边一道发丝线;预览与皮肤格
        s.pushScissor(x, bodyTop, LEFT_W, bodyBottom - bodyTop);
        s.roundRect(x, y, w, h, PageKit.PANEL_R, pal.s1(), 0, 0f);
        s.popScissor();
        s.roundRect(x + LEFT_W - hp, bodyTop, hp, bodyBottom - bodyTop, 0f, pal.hair(), 0, 0f);
        drawStage(s, g, pal, x + 9, bodyTop + 10, LEFT_W - 18, hp);
        drawChips(s, g, pal, x, bodyTop + 10 + STAGE_H + 9, hp);

        // 右列:名字、人设、大脑,可滚
        listLeft = x + LEFT_W + 8;
        int rw = w - LEFT_W - 16;
        frame.pushClip(x + LEFT_W, bodyTop, w - LEFT_W, bodyBottom - bodyTop);
        int cy = bodyTop - Math.round(scroll);
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_NAME));
        PageKit.fieldBox(frame, "name", listLeft, cy, rw, NAME_H, nameField.isFocused());
        nameField.placeholder(I18n.get(ModLanguageData.Keys.SUMMON_NAME_PLACEHOLDER));
        nameField.setBounds(listLeft + 8, cy, Math.max(8, rw - 16), NAME_H);
        ui.render(s, HostThemeColors.current(), -1, -1, now);
        cy += NAME_H;
        if (!error.isEmpty()) {
            frame.text(TextClip.fit(s, error, rw), listLeft + 1, cy + 3, pal.err());
            cy += 14;
        }
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_PERSONALITY));
        cy = personaGroup(listLeft, cy, rw);
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_BRAIN));
        cy = brainGroup(listLeft, cy, rw, x + w);
        int contentH = cy + Math.round(scroll) - bodyTop + 10;
        scrollMax = Math.max(0, contentH - (bodyBottom - bodyTop));
        scroll = Math.max(0f, Math.min(scroll, scrollMax));
        frame.popClip();

        // 底:发丝线与"召唤"
        s.roundRect(x + LEFT_W, bodyBottom, w - LEFT_W, hp, 0f, pal.hair(), 0, 0f);
        s.roundRect(x, bodyBottom, LEFT_W, hp, 0f, pal.hair(), 0, 0f);
        PageKit.primary(frame, "summon", x + 8, bodyBottom + 7, w - 16, 22, I18n.get(ModLanguageData.Keys.SUMMON_CREATE), true, this::submit);
        if (menuT.at(now) > 0.01f && menuItem != null) drawMenu(s, pal, x, y, w, h, hp, now);
    }

    private void drawStage(IDrawSurface s, GuiGraphics g, PanelPalette pal, int x, int y, int w, float hp) {
        s.roundRect(x, y, w, STAGE_H, 4f, 0, pal.s3(), hp);
        s.roundRect(x + w / 2f - 22, y + STAGE_H - 14, 44, 8, 4f, pal.s3(), 0, 0f);
        SkinChoices.Pick pick = rows.draft().skin();
        ResourceLocation skin = pick == null ? DefaultPlayerSkin.getDefaultTexture()
                : SkinTextures.faceOf(pick.choice().where() + ":" + pick.choice().name(), pick.choice().png());
        if (skin != null) {
            drawBody(g, skin, pick != null && "slim".equals(pick.variant()), x + (w - 16 * BODY_PX) / 2, y + 10);
        }
    }

    private static final int BODY_PX = 3;

    /**
     * 整个人的正面(原型的预览):头、身体、两臂、两腿各从 64×64 的皮肤上取,外层(帽子、衣服、袖子、裤腿)盖在里层上;
     * 一个皮肤像素画 {@link #BODY_PX} 个单位。纤细的手臂 3 宽,经典的 4 宽。
     */
    private void drawBody(GuiGraphics g, ResourceLocation tex, boolean slim, int x, int y) {
        g.flush();
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        int p = BODY_PX, arm = slim ? 3 : 4;
        // {屏幕上的位置与大小(皮肤像素), 贴图里的位置}:先里层、后外层
        int[][] parts = {
                {4, 0, 8, 8, 8, 8}, {4, 8, 8, 12, 20, 20},
                {4 - arm, 8, arm, 12, 44, 20}, {12, 8, arm, 12, 36, 52},
                {4, 20, 4, 12, 4, 20}, {8, 20, 4, 12, 20, 52},
                {4, 0, 8, 8, 40, 8}, {4, 8, 8, 12, 20, 36},
                {4 - arm, 8, arm, 12, 44, 36}, {12, 8, arm, 12, 52, 52},
                {4, 20, 4, 12, 4, 36}, {8, 20, 4, 12, 4, 52}};
        for (int[] q : parts) {
            g.blit(tex, x + q[0] * p, y + q[1] * p, q[2] * p, q[3] * p, q[4], q[5], q[2], q[3], 64, 64);
        }
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    /** 皮肤格:默认、文件夹里的几张、最后一格"+"(去选皮肤卡);选中的外面一圈面板色一圈正文色。 */
    private void drawChips(IDrawSurface s, GuiGraphics g, PanelPalette pal, int x, int y, float hp) {
        int total = 1 + skins.size() + 1;
        int gap = 7, cols = 3;
        int rowW = cols * CHIP + (cols - 1) * gap;
        SkinChoices.Pick pick = rows.draft().skin();
        for (int i = 0; i < total; i++) {
            int cx = x + (LEFT_W - rowW) / 2 + (i % cols) * (CHIP + gap), cy = y + (i / cols) * (CHIP + gap);
            boolean plus = i == total - 1, def = i == 0;
            SkinChoices.Choice choice = def || plus ? null : skins.get(i - 1);
            boolean on = !plus && (def ? pick == null : pick != null && pick.choice().name().equals(choice.name()));
            float sel = frame.hover("chip:" + i + ":on", on);
            if (sel > 0.01f) {
                s.roundRect(cx - 3f * sel, cy - 3f * sel, CHIP + 6f * sel, CHIP + 6f * sel, 4f + 3f * sel, 0,
                        PanelPalette.fade(pal.text(), sel), 1.5f * hp * 2);
                s.roundRect(cx - 1.5f * sel, cy - 1.5f * sel, CHIP + 3f * sel, CHIP + 3f * sel, 4f + 1.5f * sel,
                        PanelPalette.fade(pal.solid(), sel), 0, 0f);
            }
            if (plus) {
                s.roundRect(cx, cy, CHIP, CHIP, 4f, pal.s1(), 0, 0f);
                frame.icon("plus", cx + 3, cy + 3, 10, pal.text2(), 0f);
            } else {
                ResourceLocation face = def ? DefaultPlayerSkin.getDefaultTexture()
                        : SkinTextures.faceOf(choice.where() + ":" + choice.name(), choice.png());
                if (face != null) PlayerFaceRenderer.draw(g, face, cx, cy, CHIP);
            }
            final SkinChoices.Choice c = choice;
            final boolean isPlus = plus;
            chipHit(cx, cy, () -> {
                if (isPlus) host.openSkins();
                else rows.draft().set(Item.SKIN, c == null ? rows.draft().base(Item.SKIN)
                        : new SkinChoices.Pick(c, c.variant() == null ? "classic" : c.variant()));
            });
        }
    }

    private void chipHit(int cx, int cy, Runnable run) {
        chipHits.add(new int[] {cx, cy});
        chipRuns.add(run);
    }

    private final List<int[]> chipHits = new ArrayList<>();
    private final List<Runnable> chipRuns = new ArrayList<>();

    private int personaGroup(int x, int y, int w) {
        int top = y;
        List<Object> values = new ArrayList<>(rows.choices(Item.PERSONA).keySet());
        List<String> names = new ArrayList<>(rows.choices(Item.PERSONA).values());
        for (int i = 0; i < values.size(); i++) {
            Object v = values.get(i);
            var persona = v instanceof com.dwinovo.numen.api.mind.Bound b ? ClientLibraries.persona(b, ClientCompanions.viewer()) : null;
            String line = persona == null || persona.oneLine().isEmpty() ? null : persona.oneLine();
            y += PageKit.radioRow(frame, "persona:" + i, x, y, w, names.get(i), line, java.util.Objects.equals(rows.draft().value(Item.PERSONA), v),
                    i == 0, () -> rows.draft().set(Item.PERSONA, v));
        }
        PageKit.groupFrame(frame, x, top, w, y - top);
        return y;
    }

    private int brainGroup(int x, int y, int w, int right) {
        int top = y;
        Item[] items = {Item.PROVIDER, Item.VOICE, Item.MODE};
        for (int i = 0; i < items.length; i++) {
            Item item = items[i];
            boolean locked = item == Item.MODE && !host.canChooseMode();
            Map<Object, String> named = rows.choices(item);
            String current = named.getOrDefault(rows.draft().value(item), String.valueOf(rows.draft().value(item)));
            int rowY = y;
            y += PageKit.navRow(frame, "brain:" + item, x, y, w, null, SetupRows.label(item), current, null, true, i == 0,
                    locked ? null : () -> openMenu(item, x, rowY, w));
        }
        PageKit.groupFrame(frame, x, top, w, y - top);
        return y;
    }

    private void openMenu(Item item, int x, int y, int w) {
        Map<Object, String> named = rows.choices(item);
        menuItem = item;
        menuValues = new ArrayList<>(named.keySet());
        menuNames = new ArrayList<>(named.values());
        menuAnchor = new int[] {x, y, w, PageKit.ROW_DS_H};
    }

    /** 选项菜单:锚着那一行,实底、半径 5、发丝线,选中项一层 s1;往下放不下就往上。 */
    private void drawMenu(IDrawSurface s, PanelPalette pal, int px, int py, int pw, int ph, float hp, long now) {
        float a = menuT.at(now);
        int rowsN = menuNames.size();
        int h = rowsN * MENU_ROW + 6;
        int w = Math.min(menuAnchor[2], 190);
        int x = menuAnchor[0] + menuAnchor[2] - w;
        int below = menuAnchor[1] + menuAnchor[3] + 2;
        int y = below + h > py + ph - 4 ? Math.max(py + PageKit.HEAD_H, menuAnchor[1] - 2 - h) : below;
        y += Math.round((1f - a) * 4);
        s.roundRect(x - 1, y + 0.5f, w + 2, h + 2, 5.5f, PanelPalette.fade(0x14000000, a), 0, 0f);
        s.roundRect(x, y, w, h, 5f, PanelPalette.fade(pal.solid(), a), PanelPalette.fade(pal.s2(), a), hp);
        Object cur = rows.draft().value(menuItem);
        menuRects.clear();
        for (int i = 0; i < rowsN; i++) {
            int ry = y + 3 + i * MENU_ROW;
            boolean hot = mouseXY[0] >= x + 3 && mouseXY[0] < x + w - 3 && mouseXY[1] >= ry && mouseXY[1] < ry + MENU_ROW;
            boolean on = java.util.Objects.equals(cur, menuValues.get(i));
            float hv = frame.hover("menu:" + i, hot || on);
            s.roundRect(x + 3, ry, w - 6, MENU_ROW, 3f, PanelPalette.fade(pal.s1(), hv * a), 0, 0f);
            frame.text(TextClip.fit(s, menuNames.get(i), w - 6 - 8), x + 3 + 4, ry + (MENU_ROW - 8) / 2 + 1,
                    PanelPalette.fade(NumenStyle.mixColor(pal.text2(), pal.text(), hv), a));
            menuRects.add(new int[] {x + 3, ry, w - 6, MENU_ROW});
        }
        menuBox = new int[] {x, y, w, h};
    }

    private final List<int[]> menuRects = new ArrayList<>();
    private int[] menuBox = new int[4];
    private final int[] mouseXY = new int[2];

    // ---- 输入 ----

    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return true;
        if (menuItem != null) {
            for (int i = 0; i < menuRects.size(); i++) {
                int[] r = menuRects.get(i);
                if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                    rows.draft().set(menuItem, menuValues.get(i));
                    break;
                }
            }
            menuItem = null;   // 点在哪儿都收起;点在别的行上那一下不再往下走
            return true;
        }
        for (int i = chipHits.size() - 1; i >= 0; i--) {
            int[] c = chipHits.get(i);
            if (mx >= c[0] && mx < c[0] + CHIP && my >= c[1] && my < c[1] + CHIP) {
                chipRuns.get(i).run();
                return true;
            }
        }
        if (frame.click(mx, my)) return true;
        if (nameField.contains(mx, my)) return ui.mouseClicked(mx, my, button);
        ui.requestFocus(null);
        return true;
    }

    public boolean mouseScrolled(double sy) {
        if (menuItem != null) return true;
        scroll = Math.max(0f, Math.min(scrollMax, scroll - (float) sy * 12f));
        return true;
    }

    /** 键:Esc 先收菜单,再退出这一页;回车在名字框里就是"召唤"。返回是否吃掉。 */
    public boolean keyPressed(int keyCode, int modifiers) {
        if (keyCode == KeyCodes.ESCAPE) {
            if (menuItem != null) menuItem = null;
            else host.onCancel();
            return true;
        }
        if (keyCode == KeyCodes.ENTER && nameField.isFocused()) {
            submit();
            return true;
        }
        return ui.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return ui.charTyped(ch);
    }

    /**
     * 召唤前的两道校验:名字非空、名字合规。名字限定 Minecraft 官方命名规则(3~16 位英文/数字/下划线)——
     * 中文名在玩家系统各处容易出错;与服务端权威校验同一真源。配置不在这里校验:能不能绑由服务端照编辑时的规矩判,不行如实拒绝。
     */
    private void submit() {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            error = I18n.get(ModLanguageData.Keys.SUMMON_WARN_NAME);
            return;
        }
        if (!com.dwinovo.numen.api.entity.MojangSkins.validName(n)) {
            error = I18n.get(ModLanguageData.Keys.SUMMON_WARN_NAME_FORMAT);
            return;
        }
        name = n;
        host.onCreate(n, rows.draft().summonSetup(), rows.draft().bindings(), rows.draft().summonSkin());
    }
}
