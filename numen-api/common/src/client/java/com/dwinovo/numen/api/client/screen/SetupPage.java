package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.KnownSkins;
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
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.Mount;
import com.dwinovo.numen.api.mind.Slot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 配置一只同伴的整页,照原型的 Summon 与 Edit:页头,左边一列(整身预览与皮肤格),右边一列(人设、大脑、身体三组),底下的钮。
 * 两种用法共用这一页({@link #reset} 是召唤一只新的,{@link #edit} 是改一只已有的),差别只有四处:
 * 召唤多一个必填的名字、底下是一枚"召唤";编辑的页头写她的名字、大脑那一组多一行"技能"、底下是取消与保存,
 * 皮肤格只有她现在这张与"+"(换皮肤要这台电脑现签,有等待与失败,走选皮肤卡,选定就是当场换,不进草稿)。
 *
 * <p>它是整页(从右边推进来),不是居中的卡:没有暗幕。每一项有哪些选项、各叫什么、默认是什么,都在 {@link SetupRows} 里定,
 * 值记在 {@link SetupDraft}——这里只管摆。人设是一列单选;模型配置、声线是"大脑"那一组的行,点一行在它下面弹出可选的几项;
 * 游戏模式是"身体"那一组里的分段钮,主人没有改模式的权限时置灰,指着说为什么。
 */
public final class SetupPage {

    /** 提交面:选择由页收集,发包、落绑定与开别的页留在宿主。 */
    public interface Host {
        /** 召唤:名字、模式、三项绑定与皮肤。 */
        void onCreate(String name, SummonSetup setup, Map<Slot, String> bindings, SkinChoices.Pick skin);

        /** 保存对 {@code her} 的修改:宿主只落草稿里变过的项。 */
        void onSave(UUID her, SetupDraft draft);

        void onCancel();

        /** 与服务端模式门同一判据:有 gamemode 权限或主人本人在创造。 */
        boolean canChooseMode();

        /** 开选皮肤卡。{@code her} 是正在编辑的那只(选定当场换);召唤时是 {@code null}(选定写进草稿),关卡后回到这一页。 */
        void openSkins(UUID her);

        /** 开她的技能页。 */
        void openSkills(UUID her);

        String nameOf(UUID her);

        /** 名册上她此刻是不是创造。 */
        boolean creative(UUID her);
    }

    private static final int LEFT_W = 126;
    private static final int STAGE_H = 116;
    /** 预览最矮到多少(再矮就让皮肤格被压住,也比没有预览好)。 */
    private static final int STAGE_MIN_H = 52;
    private static final int CHIP = 16;
    private static final int CHIP_GAP = 7;
    private static final int CHIP_COLS = 3;
    private static final int NAME_H = 20;
    private static final int FOOT_H = 37;
    private static final int MENU_ROW = 18;
    /** 编辑时底下那两枚钮各多宽。 */
    private static final int FOOT_BTN_W = 64;

    private final Host host;
    private final SetupRows rows = new SetupRows();
    /** 正在改的那只;在召唤一只新的时是 {@code null}。 */
    private UUID editing;
    /** 这一页的交互上下文:页头、行、主按钮登记的可点处与它们的悬停过渡。 */
    private final com.dwinovo.numen.api.client.ui.frame.Frame frame = new com.dwinovo.numen.api.client.ui.frame.Frame(ClientPrefs::motion);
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

    public SetupPage(Host host) {
        this.host = host;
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
        editing = null;
        name = "";
        error = "";
        scroll = 0f;
        menuItem = null;
        menuT.snap(0f);
        nameField.setValue("");
        rows.reset(SetupDraft.summonDefaults());
        skins = SkinChoices.mine().stream().filter(SkinChoices.Choice::usable).limit(4).toList();
        ui.requestFocus(nameField);
    }

    /** 打开来改一只已有的同伴:草稿的基线是她此刻的绑定与模式;保存才落地。 */
    public void edit(UUID her) {
        editing = her;
        error = "";
        scroll = 0f;
        menuItem = null;
        menuT.snap(0f);
        CompanionView view = ClientCompanions.getOrCreate(her);
        rows.reset(SetupDraft.current(view.binding(Slot.PERSONA), view.binding(Slot.PROVIDER),
                view.binding(Slot.VOICE), host.creative(her)));
        skins = List.of();
        ui.requestFocus(null);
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
        return editing == null && nameField.isFocused();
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
        String title = editing == null ? I18n.get(ModLanguageData.Keys.SIDE_NEW_COMPANION)
                : I18n.get(ModLanguageData.Keys.EDIT_COMPANION_NAMED, host.nameOf(editing));
        PageKit.phead(frame, x, y, w, I18n.get("numen.tab.chat"), title, host::onCancel);

        bodyTop = y + PageKit.HEAD_H;
        bodyBottom = y + h - FOOT_H;
        // 左列:s1 底、右边一道发丝线;预览与皮肤格
        s.pushScissor(x, bodyTop, LEFT_W, bodyBottom - bodyTop);
        s.roundRect(x, y, w, h, PageKit.PANEL_R, pal.s1(), 0, 0f);
        s.popScissor();
        s.roundRect(x + LEFT_W - hp, bodyTop, hp, bodyBottom - bodyTop, 0f, pal.hair(), 0, 0f);
        // 面板矮的时候预览让出高度,皮肤格不被底下那一条压住
        int stageH = Math.max(STAGE_MIN_H, Math.min(STAGE_H, bodyBottom - bodyTop - 10 - 9 - chipsHeight() - 8));
        drawStage(s, g, pal, x + 9, bodyTop + 10, LEFT_W - 18, stageH, hp);
        drawChips(s, g, pal, x, bodyTop + 10 + stageH + 9, hp);

        // 右列:名字、人设、大脑、身体,可滚
        listLeft = x + LEFT_W + 8;
        int rw = w - LEFT_W - 16;
        frame.pushClip(x + LEFT_W, bodyTop, w - LEFT_W, bodyBottom - bodyTop);
        int cy = bodyTop - Math.round(scroll);
        if (editing == null) {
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
        }
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_PERSONALITY));
        cy = personaGroup(listLeft, cy, rw);
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_BRAIN));
        cy = brainGroup(listLeft, cy, rw);
        cy += PageKit.groupTitle(frame, listLeft, cy, I18n.get(ModLanguageData.Keys.SUMMON_BODY));
        cy = bodyGroup(listLeft, cy, rw);
        int contentH = cy + Math.round(scroll) - bodyTop + 10;
        scrollMax = Math.max(0, contentH - (bodyBottom - bodyTop));
        scroll = Math.max(0f, Math.min(scroll, scrollMax));
        frame.popClip();

        // 底:发丝线,召唤时一枚"召唤",编辑时取消与保存
        s.roundRect(x + LEFT_W, bodyBottom, w - LEFT_W, hp, 0f, pal.hair(), 0, 0f);
        s.roundRect(x, bodyBottom, LEFT_W, hp, 0f, pal.hair(), 0, 0f);
        if (editing == null) {
            PageKit.primary(frame, "summon", x + 8, bodyBottom + 7, w - 16, 22, I18n.get(ModLanguageData.Keys.SUMMON_CREATE), true, this::submit);
        } else {
            // 取消与保存靠右:保存是主按钮
            int right = x + w - 8;
            PageKit.primary(frame, "save", right - FOOT_BTN_W, bodyBottom + 7, FOOT_BTN_W, 22,
                    I18n.get(ModLanguageData.Keys.GUI_SETTINGS_SAVE), true, this::submit);
            PageKit.button(frame, "cancel", right - FOOT_BTN_W * 2 - 5, bodyBottom + 7, FOOT_BTN_W, 22, null,
                    I18n.get(ModLanguageData.Keys.GUI_SETTINGS_CANCEL), host::onCancel);
        }
        if (menuT.at(now) > 0.01f && menuItem != null) drawMenu(s, pal, x, y, w, h, hp, now);
    }

    private void drawStage(IDrawSurface s, GuiGraphics g, PanelPalette pal, int x, int y, int w, int h, float hp) {
        // 整个人 16×32 个皮肤像素:预览矮了就按高缩小
        float px = Math.min(BODY_PX, (h - 20) / 32f);
        s.roundRect(x, y, w, h, 4f, 0, pal.s3(), hp);
        s.roundRect(x + w / 2f - 22, y + h - 14, 44, 8, 4f, pal.s3(), 0, 0f);
        ResourceLocation skin;
        boolean slim;
        if (editing != null) {
            // 改已有的她:她此刻穿着的那张
            PlayerSkin worn = KnownSkins.of(editing);
            skin = worn.texture();
            slim = worn.model() == PlayerSkin.Model.SLIM;
        } else {
            SkinChoices.Pick pick = rows.draft().skin();
            skin = pick == null ? DefaultPlayerSkin.getDefaultTexture()
                    : SkinTextures.faceOf(pick.choice().where() + ":" + pick.choice().name(), pick.choice().png());
            slim = pick != null && "slim".equals(pick.variant());
        }
        if (skin != null) {
            g.pose().pushPose();
            g.pose().translate(x + w / 2f - 8 * px, y + h - 10 - 32 * px, 0f);
            g.pose().scale(px, px, 1f);
            drawBody(g, skin, slim);
            g.pose().popPose();
        }
    }

    /** 预览够高时一个皮肤像素画几个单位。 */
    private static final int BODY_PX = 3;

    /**
     * 整个人的正面(原型的预览),从原点起一个皮肤像素画一个单位(16 宽、32 高),放大由调用方的变换定:
     * 头、身体、两臂、两腿各从 64×64 的皮肤上取,外层(帽子、衣服、袖子、裤腿)盖在里层上。纤细的手臂 3 宽,经典的 4 宽。
     */
    private void drawBody(GuiGraphics g, ResourceLocation tex, boolean slim) {
        g.flush();
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        int arm = slim ? 3 : 4;
        // {屏幕上的位置与大小(皮肤像素), 贴图里的位置}:先里层、后外层
        int[][] parts = {
                {4, 0, 8, 8, 8, 8}, {4, 8, 8, 12, 20, 20},
                {4 - arm, 8, arm, 12, 44, 20}, {12, 8, arm, 12, 36, 52},
                {4, 20, 4, 12, 4, 20}, {8, 20, 4, 12, 20, 52},
                {4, 0, 8, 8, 40, 8}, {4, 8, 8, 12, 20, 36},
                {4 - arm, 8, arm, 12, 44, 36}, {12, 8, arm, 12, 52, 52},
                {4, 20, 4, 12, 4, 36}, {8, 20, 4, 12, 4, 52}};
        for (int[] q : parts) {
            g.blit(tex, q[0], q[1], q[2], q[3], q[4], q[5], q[2], q[3], 64, 64);
        }
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    /**
     * 皮肤格:默认、文件夹里的几张、最后一格"+"(去选皮肤卡);选中的外面一圈面板色一圈正文色。
     * 编辑时只有两格:她现在这张(选中着)与"+"。
     */
    private void drawChips(IDrawSurface s, GuiGraphics g, PanelPalette pal, int x, int y, float hp) {
        int total = 1 + skins.size() + 1;
        int gap = CHIP_GAP, cols = CHIP_COLS;
        int rowW = cols * CHIP + (cols - 1) * gap;
        SkinChoices.Pick pick = rows.draft().skin();
        for (int i = 0; i < total; i++) {
            int cx = x + (LEFT_W - rowW) / 2 + (i % cols) * (CHIP + gap), cy = y + (i / cols) * (CHIP + gap);
            boolean plus = i == total - 1, def = i == 0;
            SkinChoices.Choice choice = def || plus ? null : skins.get(i - 1);
            boolean on = !plus && (editing != null || (def ? pick == null : pick != null && pick.choice().name().equals(choice.name())));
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
                ResourceLocation face = editing != null ? KnownSkins.of(editing).texture()
                        : def ? DefaultPlayerSkin.getDefaultTexture()
                        : SkinTextures.faceOf(choice.where() + ":" + choice.name(), choice.png());
                if (face != null) PlayerFaceRenderer.draw(g, face, cx, cy, CHIP);
            }
            final SkinChoices.Choice c = choice;
            final boolean isPlus = plus;
            chipHit(cx, cy, () -> {
                if (isPlus) host.openSkins(editing);
                else if (editing != null) return;   // 她现在这张:已经穿着
                else if (c == null) rows.draft().reset(Item.SKIN);
                else rows.draft().set(Item.SKIN, new SkinChoices.Pick(c, c.variant() == null ? "classic" : c.variant()));
            });
        }
    }

    /** 皮肤格占的高:一格"现在这张或默认"、文件夹里的几张、一格"+",每行 {@link #CHIP_COLS} 格。 */
    private int chipsHeight() {
        int rowsN = (1 + skins.size() + 1 + CHIP_COLS - 1) / CHIP_COLS;
        return rowsN * CHIP + (rowsN - 1) * CHIP_GAP;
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
            var persona = v instanceof EntryId id ? ClientLibraries.persona(id) : null;
            String line = persona == null ? "" : EntryWords.meta(persona.base(), persona.oneLine());   // 名字相同的靠来源分得清
            y += PageKit.radioRow(frame, "persona:" + i, x, y, w, names.get(i), line.isEmpty() ? null : line, java.util.Objects.equals(rows.draft().value(Item.PERSONA), v),
                    RowPlace.of(i, values.size()), () -> rows.draft().set(Item.PERSONA, v));
        }
        PageKit.groupFrame(frame, x, top, w, y - top);
        return y;
    }

    private int brainGroup(int x, int y, int w) {
        int top = y;
        Item[] items = {Item.PROVIDER, Item.VOICE};
        int count = items.length + (editing != null ? 1 : 0);   // 编辑时下面多一行技能
        for (int i = 0; i < items.length; i++) {
            Item item = items[i];
            Map<Object, String> named = rows.choices(item);
            String current = named.getOrDefault(rows.draft().value(item), String.valueOf(rows.draft().value(item)));
            int rowY = y;
            y += PageKit.navRow(frame, "brain:" + item, x, y, w, null, SetupRows.label(item), current, null, true, RowPlace.of(i, count),
                    () -> openMenu(item, x, rowY, w));
        }
        if (editing != null) {
            // 她带哪些技能:名单不在草稿里,点了去她的技能页当场改
            List<ClientLibraries.Skill> library = ClientLibraries.skills();
            List<EntryId> mounted = ClientCompanions.getOrCreate(editing).mounted(Mount.SKILLS);
            long carried = library.stream().filter(sk -> mounted.contains(sk.id())).count();
            y += PageKit.navRow(frame, "brain:skills", x, y, w, null, I18n.get("numen.settings.nav.skills"),
                    I18n.get(ModLanguageData.Keys.SKILL_COUNT, carried, library.size()), null, true, RowPlace.LAST,
                    () -> host.openSkills(editing));
        }
        PageKit.groupFrame(frame, x, top, w, y - top);
        return y;
    }

    /** 身体那一组:游戏模式。主人没有改模式的权限时置灰,指着说为什么。 */
    private int bodyGroup(int x, int y, int w) {
        int top = y;
        Map<Object, String> modes = rows.choices(Item.MODE);
        List<Object> values = new ArrayList<>(modes.keySet());
        y += PageKit.segmentRow(frame, "body:mode", x, y, w, SetupRows.label(Item.MODE), new ArrayList<>(modes.values()),
                null, values.indexOf(rows.draft().value(Item.MODE)), RowPlace.ONLY, I18n.get(ModLanguageData.Keys.SETUP_MODE_LOCKED),
                host.canChooseMode() ? i -> rows.draft().set(Item.MODE, values.get(i)) : null);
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
            frame.text(TextClip.fit(s, menuNames.get(i), w - 6 - 8), x + 3 + 4, NumenStyle.textTop(ry, MENU_ROW),
                    PanelPalette.fade(NumenStyle.mixColor(pal.text2(), pal.text(), hv), a));
            menuRects.add(new int[] {x + 3, ry, w - 6, MENU_ROW});
        }
        menuBox = new int[] {x, y, w, h};
    }

    private final List<int[]> menuRects = new ArrayList<>();
    private int[] menuBox = new int[4];
    private final int[] mouseXY = new int[2];

    // ---- 输入 ----

    /** 指针停在这一点上该说的那句话;没有是 {@code null}。 */
    public String tipAt(double mx, double my) {
        return menuItem != null ? null : frame.tipAt(mx, my);
    }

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
        if (editing == null && nameField.contains(mx, my)) return ui.mouseClicked(mx, my, button);
        ui.requestFocus(null);
        return true;
    }

    public boolean mouseScrolled(double sy) {
        if (menuItem != null) return true;
        scroll = Math.max(0f, Math.min(scrollMax, scroll - (float) sy * 12f));
        return true;
    }

    /** 键:Esc 先收菜单,再退出这一页;召唤时回车在名字框里就是"召唤"。返回是否吃掉。 */
    public boolean keyPressed(int keyCode, int modifiers) {
        if (keyCode == KeyCodes.ESCAPE) {
            if (menuItem != null) menuItem = null;
            else host.onCancel();
            return true;
        }
        if (keyCode == KeyCodes.ENTER && editing == null && nameField.isFocused()) {
            submit();
            return true;
        }
        return ui.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return ui.charTyped(ch);
    }

    /**
     * 编辑时交草稿给宿主。召唤前的两道校验:名字非空、名字合规。名字限定 Minecraft 官方命名规则(3~16 位英文/数字/下划线)——
     * 中文名在玩家系统各处容易出错;与服务端权威校验同一真源。配置不在这里校验:能不能绑由服务端照编辑时的规矩判,不行如实拒绝。
     */
    private void submit() {
        if (editing != null) {
            host.onSave(editing, rows.draft());
            return;
        }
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
