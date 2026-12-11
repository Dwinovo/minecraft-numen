package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.LibraryTables;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.client.ui.widget.Badge;
import com.dwinovo.numen.api.client.ui.widget.InlineAlert;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.Toggle;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.mcp.server.McpAccessPrompt;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.mcp.server.McpConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

/**
 * 外接大脑分区(我们当 MCP 服务器,把同伴交给外面的 AI 驱动),照原型成组:
 * <ul>
 *   <li>总开关一组:开着时开关左边报一句接上没接上(等待接入,或者谁在用、多久前动过);</li>
 *   <li>"连接"一组:地址(右边的值与一枚复制钮)、访问令牌(令牌不在这里——它们是主人在游戏里用 {@code /numen token} 发的,
 *       每张带着主人、作用域和身份,所以这一行只告诉人去哪发);</li>
 *   <li>"高级设置"一组:点开在原地展开端口、允许局域网、调用超时、不暴露的工具与保存;</li>
 *   <li>底部一条:复制接入提示词。</li>
 * </ul>
 *
 * <p>端口、局域网、超时、不暴露的工具是草稿,保存才落地:没改过的项跟着服务端的配置走,改过的记在这一页上,保存成功后交回配置。
 * 总开关拨了就生效。这一页开着时每两秒向服务端要一次最新的状态。
 */
final class BrainSection extends SectionPage {

    private static final int NUM_FIELD_W = 60;
    private static final int TEXT_FIELD_W = 132;
    private static final int SAVE_H = 16;

    /** 高级设置里的三个输入框:要接键盘,是控件,每帧摆到各自那一行上。 */
    private final UiRoot ui = new UiRoot();
    private final UiRoot fixedUi = new UiRoot();
    private final Scroller scroller = new Scroller();
    /** 回执(已复制、已保存)。 */
    private final InlineAlert notice = fixedUi.add(new InlineAlert());
    private final TextField portField, timeoutField, hiddenField;

    private boolean advancedOpen;
    /** 这一帧高级设置露出了多少(0 到 1):没全开时里面的输入框不接点击。 */
    private float advancedShown;
    /** 草稿;{@code null} = 这一项跟着配置走(刚进来,以及保存成功之后)。 */
    private String portText, timeoutText, hiddenText;
    private Boolean lanOn;
    /** 输入框里摆着的是哪一份配置;配置变了而这一项没有草稿,框里的字跟着换。 */
    private ClientLibraries.McpServerState shownFor;
    /** 正在往输入框里填配置的值(不是人在改,不算草稿)。 */
    private boolean filling;
    private long lastAskMs;

    BrainSection(Host host) {
        super(host);
        Minecraft mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        // 文本编辑交给真 EditBox(只收事件、不自绘),画面仍归 NumenUI:输入法辅助模组靠这个认出这些框,见 McTextInput
        ui.setInputFactory(McTextInput.factory());
        portField = ui.add(new TextField("", v -> {
            if (!filling) portText = v;
        }).numeric());
        timeoutField = ui.add(new TextField("", v -> {
            if (!filling) timeoutText = v;
        }).numeric());
        hiddenField = ui.add(new TextField("", v -> {
            if (!filling) hiddenText = v;
        }).placeholder(t("numen.brain.hidden_hint")));
    }

    @Override String title() { return t("numen.settings.nav.brain"); }

    @Override void entered() {
        portText = timeoutText = hiddenText = null;
        lanOn = null;
        shownFor = null;
        ClientCompanions.library().ask(LibraryDesk.MCP_SERVER);
    }

    @Override protected void build() {}

    private static ClientLibraries.McpServerState state() {
        return ClientLibraries.mcpServer();
    }

    /** 没有草稿的框里摆上配置此刻的值。 */
    private void fill(ClientLibraries.McpServerState st) {
        if (st.sameConfig(shownFor)) return;
        shownFor = st;
        filling = true;
        if (portText == null) portField.setValue(String.valueOf(st.port()));
        if (timeoutText == null) timeoutField.setValue(String.valueOf(st.callTimeoutSeconds()));
        if (hiddenText == null) hiddenField.setValue(String.join(", ", st.hiddenTools()));
        filling = false;
    }

    @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
        long now = clock();
        if (now - lastAskMs > 2_000) {
            lastAskMs = now;
            ClientCompanions.library().ask(LibraryDesk.MCP_SERVER);
        }
        int gx = bodyX(), gw = bodyW();
        ClientLibraries.McpServerState st = state();
        if (st == null) {
            // 不是管理员(或服务端还没说)
            PageKit.paragraph(f, gx + 1, contentTop(), gw - 2, t("numen.brain.admin_only"), f.pal().text2());
            return;
        }
        fill(st);
        var s = f.surface();
        int right = gx + gw - PageKit.ROW_PAD_X;
        int cy = scroll(f, scroller, footTop());

        // 总开关:拨了就生效
        int top = cy;
        int switchY = cy;
        cy += PageKit.toggleRow(f, "brain:on", gx, cy, gw, 0, t("numen.brain.enable"), t("numen.brain.enable_about"), st.enabled(),
                RowPlace.ONLY, null, () -> put("enabled", !st.enabled()));
        if (st.enabled()) {
            String badge = statusLine(st);
            int bw = s.textWidth(badge) + 8;
            Badge.draw(s, badge, right - Toggle.W - 6 - bw, switchY + (PageKit.ROW_DS_H - s.lineHeight()) / 2,
                    st.clientName() == null ? c.warning() : c.success(), 0xFFFFFFFF);
        }
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        // 起服没成功时在开关下面说原因
        String err = st.lastError();
        if (err != null && !st.enabled()) {
            cy += 5 + PageKit.paragraph(f, gx + 2, cy + 5, gw - 4, I18n.get("numen.brain.start_failed", err), c.danger());
        }

        // 接入要用的两样
        cy += PageKit.groupTitle(f, gx, cy, t("numen.brain.connection"));
        top = cy;
        int copyX = right - PageKit.ICON_BUTTON + 4;
        String endpointName = t("numen.brain.endpoint");
        String endpoint = TextClip.fit(s, st.endpoint(),
                Math.max(0, copyX - 4 - (gx + PageKit.ROW_PAD_X + s.textWidth(endpointName) + 8)));
        int endpointY = cy;
        cy += PageKit.row(f, gx, cy, gw, endpointName, null, right - (copyX - 4 - s.textWidth(endpoint)), RowPlace.FIRST);
        f.text(endpoint, copyX - 4 - s.textWidth(endpoint), NumenStyle.textTop(endpointY, PageKit.ROW_H), f.pal().text2());
        PageKit.iconButton(f, "brain:copy", copyX, endpointY + (PageKit.ROW_H - PageKit.ICON_BUTTON) / 2, "copy", t("numen.brain.copy"),
                () -> copy(state().endpoint()));
        cy += PageKit.row(f, gx, cy, gw, t("numen.brain.token"), t("numen.brain.token_how"), 0, RowPlace.LAST);
        PageKit.groupFrame(f, gx, top, gw, cy - top);

        // 高级设置:在原地展开
        cy += PageKit.GROUP_GAP;
        top = cy;
        advancedShown = f.anim("brain:advanced", advancedOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        // 收着时这一组只有这一行;开着时它下面还有行
        cy += PageKit.foldRow(f, "brain:fold", gx, cy, gw, t("numen.brain.advanced"), advancedShown,
                advancedShown > 0.01f ? RowPlace.FIRST : RowPlace.ONLY, () -> advancedOpen = !advancedOpen);
        boolean lan = lanNow();
        boolean portOk = portValue() >= 1 && portValue() <= 65535;
        // 框上的错话人一改就撤(控件自己管);这里只在端口不成数、越界时挂上
        if (!portOk) portField.setError(t("numen.brain.port_range"));
        if (advancedShown > 0.01f) {
            // 行照全开时的样子摆,露出多高跟着开合走
            int fullH = advancedHeight(f, gw, lan);
            int shownH = Math.round(fullH * advancedShown);
            f.pushClip(gx, cy, gw, shownH);
            int ay = cy;
            // 端口与"允许局域网"是上面那条地址的两截:后者关是只听本机,开是听所有网卡
            ay += fieldRow(f, gx, ay, gw, t("numen.brain.port"), portField, right, NUM_FIELD_W);
            ay += PageKit.toggleRow(f, "brain:lan", gx, ay, gw, 0, t("numen.brain.lan"), null, lan, RowPlace.MIDDLE, null, () -> lanOn = !lanNow());
            if (lan) {
                // 绑到所有网卡这件事本身会成功,只是端点成了明文 HTTP:按自家判据是 warning 不是 danger
                ay += PageKit.paragraph(f, gx + PageKit.ROW_PAD_X, ay, gw - 2 * PageKit.ROW_PAD_X, t("numen.brain.lan_warn"), c.warning()) + 4;
            }
            ay += fieldRow(f, gx, ay, gw, t("numen.brain.timeout"), timeoutField, right, NUM_FIELD_W);
            ay += fieldRow(f, gx, ay, gw, t("numen.brain.hidden_tools"), hiddenField, right,
                    Math.max(40, Math.min(TEXT_FIELD_W, gw - 2 * PageKit.ROW_PAD_X - s.textWidth(t("numen.brain.hidden_tools")) - 8)));
            int saveY = ay;
            ay += PageKit.row(f, gx, ay, gw, null, null, 0, RowPlace.LAST);
            String saveLabel = saveLabel(st);
            int sw = s.textWidth(saveLabel) + 14;
            PageKit.primary(f, "brain:save", right - sw, saveY + (PageKit.ROW_H - SAVE_H) / 2, sw, SAVE_H, saveLabel, portOk, this::save);
            ui.renderContent(s, c, advancedShown > 0.99f ? mouseX : -10000, advancedShown > 0.99f ? mouseY : -10000, now);
            f.popClip();
            cy += shownH;
        }
        PageKit.groupFrame(f, gx, top, gw, cy - top);
        scroller.end(f, cy + 10);

        int by = foot(f);
        String promptLabel = t("numen.brain.copy_prompt");
        int pw = PageKit.buttonWidth(f, "copy", promptLabel);
        PageKit.button(f, "brain:prompt", gx, by, pw, FOOT_BUTTON_H, "copy", promptLabel, () -> copy(McpAccessPrompt.build(state().endpoint())));
        notice.setBounds(gx + pw + 8, by + 1, gw - pw - 8, 16);
        fixedUi.render(s, c, mouseX, mouseY, now);
    }

    /** 高级设置全开时里面那几行一共多高。 */
    private int advancedHeight(Frame f, int gw, boolean lan) {
        int warn = lan ? com.dwinovo.numen.api.client.ui.TextWrap.wrap(t("numen.brain.lan_warn"), gw - 2 * PageKit.ROW_PAD_X,
                f.surface()::textWidth, 0).size() * 11 + 4 : 0;
        return PageKit.ROW_H * 5 + warn;
    }

    /** 一行名字加一个输入框:框的右缘在 {@code right}、宽 {@code fw}。返回行高。 */
    private static int fieldRow(Frame f, int gx, int cy, int gw, String label, TextField field, int right, int fw) {
        int h = PageKit.row(f, gx, cy, gw, label, null, fw, RowPlace.MIDDLE);
        field.setBounds(right - fw, NumenStyle.centerIn(cy, h, NumenStyle.CONTROL_H), fw, NumenStyle.CONTROL_H);
        return h;
    }

    // ---- 草稿与保存 ----

    private boolean lanNow() {
        return lanOn != null ? lanOn : state().lanExposed();
    }

    /** 草稿里的端口;空的或不成数是 -1。 */
    private int portValue() {
        if (portText == null) {
            return state().port();
        }
        try {
            return Integer.parseInt(portText.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 端点改了且服务在跑,这次保存要重开服务,钮如实说。 */
    private String saveLabel(ClientLibraries.McpServerState cfg) {
        boolean endpointChanged = portValue() != cfg.port() || lanNow() != cfg.lanExposed();
        return t(cfg.enabled() && endpointChanged ? "numen.brain.save_restart" : "numen.brain.save");
    }

    private void save() {
        ClientLibraries.McpServerState cfg = state();
        JsonArray hidden = new JsonArray();
        for (String piece : (hiddenText == null ? String.join(",", cfg.hiddenTools()) : hiddenText).split(",")) {
            String name = piece.strip();
            if (!name.isEmpty()) hidden.add(name);
        }
        int timeout = cfg.callTimeoutSeconds();
        if (timeoutText != null && !timeoutText.isBlank()) {
            try {
                timeout = Integer.parseInt(timeoutText.strip());
            } catch (NumberFormatException e) {
                timeout = cfg.callTimeoutSeconds();
            }
        }
        JsonObject body = new JsonObject();
        body.addProperty("host", lanNow() ? McpConfig.ANY_HOST : McpConfig.LOOPBACK);
        body.addProperty("port", portValue());
        body.addProperty("callTimeoutSeconds", Math.max(1, timeout));
        body.add("hiddenTools", hidden);
        ClientCompanions.library().put(LibraryDesk.MCP_SERVER, body, this::settleSave);
    }

    /** 拨总开关,只改这一项。 */
    private static void put(String key, boolean value) {
        JsonObject body = new JsonObject();
        body.addProperty(key, value);
        ClientCompanions.library().put(LibraryDesk.MCP_SERVER, body);
    }

    /** 服务端答了保存:办成,草稿作废、配置重新成为真源;没办成(最常见是端口被占),话挂在端口那个框上。 */
    private void settleSave(LibraryTables.Reply reply) {
        if (reply.ok()) {
            portText = timeoutText = hiddenText = null;
            lanOn = null;
            shownFor = null;
            notice.show(InlineAlert.Severity.SUCCESS, t("numen.brain.saved"), 2_000);
        } else {
            portField.setError(I18n.get("numen.brain.port_taken", portValue()));
        }
    }

    private void copy(String text) {
        ui.copyToClipboard(text);
        notice.show(InlineAlert.Severity.SUCCESS, t("numen.brain.copied"), 1_500);
    }

    /** 开着时的一句:等谁来接,或者谁在用、多久前活跃过。关着不说——开关自己就说明了。 */
    private static String statusLine(ClientLibraries.McpServerState mcp) {
        String who = mcp.clientName();
        if (who == null) return t("numen.brain.status_waiting");
        return I18n.get("numen.brain.status_connected", who, sinceLabel(mcp.lastActivityMs()));
    }

    private static String sinceLabel(long stampMs) {
        long sec = Math.max(0, (System.currentTimeMillis() - stampMs) / 1000);
        if (sec < 60) return I18n.get("numen.brain.since_sec", sec);
        return I18n.get("numen.brain.since_min", sec / 60);
    }

    // ---- 事件 ----

    /** 高级设置全开着、这一点又在滚动视口里,里面的输入框才接点击。 */
    private boolean fieldsLive(double my) {
        return advancedOpen && advancedShown > 0.99f && inScroll(my, footTop());
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        return built() && button == 0 && fieldsLive(my) && ui.mouseClicked(mx, my, button);
    }

    @Override public boolean keyPressed(int keyCode, int modifiers) {
        if (!built() || !advancedOpen) return false;
        // 在任何一个框里按回车就是保存(端口不对时回车不办事)
        if (keyCode == KeyCodes.ENTER && ui.focusedWidget() instanceof TextField) {
            if (portValue() >= 1 && portValue() <= 65535) save();
            return true;
        }
        return ui.keyPressed(keyCode, modifiers);
    }

    @Override public boolean charTyped(char ch) {
        return built() && advancedOpen && ui.charTyped(ch);
    }

    private static String t(String key) {
        return I18n.get(key);
    }
}
