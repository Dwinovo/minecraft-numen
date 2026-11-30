package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.owner.Libraries;
import com.dwinovo.numen.permission.Preset;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 权限分区——主人管自己名下每只同伴的权限设置,照原型:顶上一排同伴的格子选"在看谁的",行尾是三个预设(只看、全放行、恢复出厂);
 * 下面一组八行,每种动作一个档位(分段钮,三格各有各的状态色,点哪个设哪个);再下面是她每种动作"不用问"的名单
 * ({@link LibraryListPanel}:按动作分节,右键能删)。
 * 读的是服务端的同一份({@link ClientLibraries#permission},命令 {@code /numen permission show} 读的也是它),写的都是请求,
 * 办不办由服务端判。
 */
final class PermissionSection extends SectionPage {

    private static final List<Tier> TIERS = Arrays.asList(Tier.values());
    private static final List<Preset> PRESETS = Arrays.asList(Preset.values());
    private static final int CHIP_H = 18;
    private static final int CHIP_FACE = 12;
    /** 同伴那一排格子下面留的空。 */
    private static final int CHIPS_GAP = 6;
    /** 档位那一组与名单之间的空;有名单时名单至少占多高。 */
    private static final int LIST_GAP = 6;
    private static final int LIST_MIN_H = 72;

    private final Scroller scroller = new Scroller();
    private final LibraryListPanel<ClientLibraries.PermissionListed> listed;
    /** 在看谁的;她不在名册上了就换成第一只。 */
    private UUID selected;
    /** 同伴多到一排放不下时,格子横着滚了多少。 */
    private int chipScroll;
    /** 名单上一回是照哪块矩形搭的;变了才重搭。 */
    private int[] listRect = new int[4];

    /** 服务端那张表读成的样子,表的版本不变就一直用它。 */
    private ClientLibraries.Permission snapshot = ClientLibraries.Permission.EMPTY;
    private long snapshotVersion = -1;

    PermissionSection(Host host) {
        super(host);
        listed = new LibraryListPanel<ClientLibraries.PermissionListed>(
                this::listedForHer,
                r -> new LibraryListPanel.Row(r.entry(), null, false, null),
                r -> I18n.get(ModLanguageData.Keys.PERMISSION_DELETE_CONFIRM, r.entry()),
                r -> ClientLibraries.deleteListed(r.companion(), r.verb(), r.entry()),
                null)
                .withSections(ClientLibraries.PermissionListed::verb, PermissionSection::sections)
                .following(Libraries.PERMISSION);
    }

    @Override String title() { return I18n.get("numen.settings.nav.permission"); }

    @Override protected String sharedNoteKey() { return ModLanguageData.Keys.SHARE_RULES_BY; }

    @Override void entered() {
        selected = host.uuid();   // 面板对着谁,先看谁的
        chipScroll = 0;
        ClientCompanions.library().ask(Libraries.PERMISSION);
    }

    @Override LibraryListPanel.HeaderAction headerAction() {
        return built() ? listed.headerAction() : null;
    }

    @Override protected void build() {
        listRect = new int[4];
    }

    private ClientLibraries.Permission permission() {
        long version = ClientCompanions.library().version(Libraries.PERMISSION);
        if (version != snapshotVersion) {
            snapshotVersion = version;
            snapshot = ClientLibraries.permission();
        }
        return snapshot;
    }

    private List<ClientLibraries.PermissionListed> listedForHer() {
        return permission().listed().stream().filter(r -> r.companion().equals(selected)).toList();
    }

    /** 八节按动作的次序排;有条目才显示。 */
    private static List<LibraryListPanel.Section> sections() {
        List<LibraryListPanel.Section> out = new ArrayList<>();
        for (Verb verb : Verb.values()) {
            out.add(new LibraryListPanel.Section(verb.word(),
                    I18n.get(ModLanguageData.Keys.PERMISSION_VERB_PREFIX + verb.word()), null, null, null, false));
        }
        return out;
    }

    @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
        ClientLibraries.Permission now = permission();
        List<UUID> companions = now.companions();
        int gx = bodyX(), gw = bodyW();
        if (companions.isEmpty()) {
            PageKit.paragraph(f, gx + 1, contentTop(), gw - 2, I18n.get(ModLanguageData.Keys.PERMISSION_NO_COMPANIONS), f.pal().text2());
            return;
        }
        if (!companions.contains(selected)) {
            selected = companions.get(0);
        }
        UUID her = selected;

        // 顶上一排:在看谁的,与她的三个预设
        int rowY = contentTop();
        int presetsLeft = presets(f, her, gx + gw, rowY);
        chips(f, now, companions, gx, rowY, presetsLeft - 8 - gx);

        // 名单有条目才占地方;档位那一组在它上面滚
        int tiersTop = rowY + CHIP_H + CHIPS_GAP;
        boolean hasList = !listedForHer().isEmpty();
        int listH = hasList ? Math.max(LIST_MIN_H, bodyBottom() - tiersTop - Verb.values().length * PageKit.ROW_H - LIST_GAP) : 0;
        int tiersBottom = hasList ? bodyBottom() - listH - LIST_GAP : y + h;

        List<String> tierNames = TIERS.stream().map(t -> I18n.get(ModLanguageData.Keys.PERMISSION_TIER_PREFIX + t.word())).toList();
        // 三档各有各的状态色:允许是成功色、询问是等你的颜色、拒绝是出错色(原型的 .seg.pm)
        int[] tones = TIERS.stream().mapToInt(t -> switch (t.word()) {
            case "allow" -> c.success();
            case "deny" -> c.danger();
            default -> c.warning();
        }).toArray();
        int cy = scroller.begin(f, x, tiersTop, w, tiersBottom - tiersTop);
        int top = cy;
        for (Verb verb : Verb.values()) {
            cy += PageKit.segmentRow(f, "perm:" + her + ":" + verb.word(), gx, cy, gw,
                    I18n.get(ModLanguageData.Keys.PERMISSION_VERB_PREFIX + verb.word()), tierNames, tones, tierIndex(now, her, verb),
                    RowPlace.of(verb.ordinal(), Verb.values().length), null, pick -> ClientLibraries.setTier(her, verb.word(), TIERS.get(pick).word()));
        }
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        scroller.end(f, cy + (hasList ? 0 : 10));

        if (hasList) {
            int listTop = tiersBottom + LIST_GAP;
            int[] rect = {gx, listTop, gw, bodyBottom() - listTop};
            if (!Arrays.equals(rect, listRect)) {
                listRect = rect;
                listed.build(rect[0], rect[1], rect[2], rect[3], x, y, w, h);
            }
            listed.render(f.surface(), c, mouseX, mouseY, clock());
        }
    }

    /** 三个预设钮从 {@code right} 往左排在同伴那一排上。返回最左一枚的左缘。 */
    private static int presets(Frame f, UUID her, int right, int rowY) {
        for (int i = PRESETS.size() - 1; i >= 0; i--) {
            Preset preset = PRESETS.get(i);
            right -= PageKit.smallButton(f, "perm:preset:" + preset.word(), right, rowY, CHIP_H,
                    I18n.get(ModLanguageData.Keys.PERMISSION_PRESET_PREFIX + preset.word()),
                    () -> ClientLibraries.applyPreset(her, preset.word())) + 2;
        }
        return right + 2;
    }

    /** 同伴的格子(原型的 .fchip):一张脸加名字,选中的那格一圈发丝线;一排放不下时滚轮横着滚。 */
    private void chips(Frame f, ClientLibraries.Permission now, List<UUID> companions, int left, int rowY, int room) {
        var s = f.surface();
        PanelPalette pal = f.pal();
        int total = 0;
        for (UUID companion : companions) {
            total += chipWidth(f, nameOf(now, companion)) + 3;
        }
        int max = Math.max(0, total - 3 - room);
        chipScroll = Math.max(0, Math.min(chipScroll, max));
        f.pushClip(left, rowY, room, CHIP_H);
        f.wheel(left, rowY, room, CHIP_H, amount -> chipScroll = (int) Math.max(0, Math.min(max, chipScroll - amount * 24)));
        int cx = left - chipScroll;
        for (UUID companion : companions) {
            String name = nameOf(now, companion);
            int cw = chipWidth(f, name);
            boolean on = companion.equals(selected);
            float sel = f.hover("perm:chip:" + companion + ":on", on);
            float hv = f.hover("perm:chip:" + companion, f.over(cx, rowY, cw, CHIP_H));
            s.roundRect(cx, rowY, cw, CHIP_H, NumenStyle.R_SURFACE, 0, PanelPalette.fade(pal.text3(), sel), f.hairline());
            SkillSources.face(s, companion, cx + 3, rowY + (CHIP_H - CHIP_FACE) / 2, CHIP_FACE);
            f.text(name, cx + 3 + CHIP_FACE + 4, NumenStyle.textTop(rowY, CHIP_H), NumenStyle.mixColor(pal.text2(), pal.text(), Math.max(sel, hv)));
            f.hit(cx, rowY, cw, CHIP_H, () -> {
                selected = companion;
                listRect = new int[4];   // 名单换成她的
            });
            cx += cw + 3;
        }
        f.popClip();
    }

    private static int chipWidth(Frame f, String name) {
        return 3 + CHIP_FACE + 4 + f.surface().textWidth(name) + 7;
    }

    private static String nameOf(ClientLibraries.Permission now, UUID companion) {
        return now.tiers().stream().filter(t -> t.companion().equals(companion)).findFirst()
                .map(ClientLibraries.PermissionTier::name).orElse("?");
    }

    /** 这只同伴服务端此刻存的这种动作的档位是三格里的第几格。 */
    private static int tierIndex(ClientLibraries.Permission now, UUID companion, Verb verb) {
        for (ClientLibraries.PermissionTier t : now.tiers()) {
            if (t.companion().equals(companion) && t.verb().equals(verb.word())) {
                Tier tier = Tier.byWord(t.tier());
                return tier == null ? 0 : TIERS.indexOf(tier);
            }
        }
        return 0;
    }

    /** 名单此刻在画(她有条目)。 */
    private boolean listShown() {
        return built() && !Objects.equals(listRect[3], 0) && !listedForHer().isEmpty();
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        return listShown() && listed.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double amount) {
        return listShown() && my >= listRect[1] && listed.mouseScrolled(mx, my, amount);
    }

    @Override public boolean keyPressed(int keyCode, int modifiers) {
        return listShown() && listed.keyPressed(keyCode, modifiers);
    }
}
