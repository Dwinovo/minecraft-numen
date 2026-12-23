package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.platform.ClientServices;
import com.dwinovo.numen.api.client.stt.MicrophoneManager;
import com.dwinovo.numen.api.client.stt.SttProviders;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.client.ui.widget.Dropdown;
import com.dwinovo.numen.api.client.ui.widget.InlineAlert;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.platform.services.ISttSettings;
import net.minecraft.util.Mth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * 语音输入(STT)分区,照原型成组:识别服务一组(服务商、API key、模型、Base URL;接口不收模型的没有模型那一行),麦克风自成一组,底部一条里是保存。
 * 服务商下拉联动(换商预填模型与基址);key 掩码;模型两种样子(有预设时是下拉加"自定义…",选了自定义换成输入框加一枚回预设的钮);
 * 保存落配置并说一声"已保存"。每次进这一页从已存的配置重新填,没保存的改动不留。
 *
 * <p>行是页上直接画的({@link PageKit});下拉与输入框要接键盘和弹层,是控件,每帧摆到各自那一行上。
 */
final class SttSection extends SectionPage {

    /** 行里输入框的宽(原型 .set .li .field)与它左边至少留给名字的宽。 */
    private static final int FIELD_W = 132;
    private static final int LABEL_MIN_W = 70;
    private static final int SAVE_W = 54;

    private final UiRoot ui = new UiRoot();
    /** 不跟着滚的:底部那一条里的回执。 */
    private final UiRoot fixedUi = new UiRoot();
    private final Scroller scroller = new Scroller();
    private final InlineAlert saved = fixedUi.add(new InlineAlert());

    private String provider = "";
    private String key = "";
    private String baseUrl = "";
    private String model = "";
    private String mic = "";
    private boolean customModel;

    private Dropdown providerPick, modelPick, micPick;
    private TextField keyField, modelField, baseUrlField;
    private List<String> providerIds = List.of();
    private List<String> modelIds = List.of();
    private List<String> micIds = List.of();

    SttSection(Host host) {
        super(host);
        Minecraft mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        // 文本编辑交给真 EditBox(只收事件、不自绘),画面仍归 NumenUI:输入法辅助模组靠这个认出这些框,见 McTextInput
        ui.setInputFactory(McTextInput.factory());
    }

    @Override String title() { return I18n.get(ModLanguageData.Keys.STT_NAV); }

    @Override void entered() {
        ISttSettings cfg = ClientServices.STT;
        provider = cfg.getSttProvider();
        key = savedKey(SttProviders.byId(provider));
        baseUrl = cfg.getSttBaseUrl();
        model = cfg.getSttModel();
        mic = cfg.getSttMicrophone() == null ? "" : cfg.getSttMicrophone();
        SttProviders.Option seed = SttProviders.byId(provider);
        customModel = seed.models().isEmpty() || !seed.models().contains(model);
    }

    /** 控件随状态换(换商、模型在下拉与输入框之间换):照此刻的草稿重搭一遍。 */
    @Override protected void build() {
        ui.clear();
        ui.setViewport(viewport());
        SttProviders.Option opt = SttProviders.byId(provider);
        provider = opt.id();

        providerIds = new ArrayList<>();
        List<String> providerNames = new ArrayList<>();
        for (SttProviders.Option o : SttProviders.all()) {
            providerIds.add(o.id());
            providerNames.add(o.label());
        }
        providerPick = ui.add(new Dropdown(providerNames, Math.max(0, providerIds.indexOf(provider)), this::onProviderPicked)
                .row(t(ModLanguageData.Keys.GUI_SETTINGS_PROVIDER), PageKit.ROW_PAD_X, RowPlace.FIRST));

        keyField = ui.add(new TextField(key, v -> key = v).masked(true)
                .placeholder(opt.backend().keyHint().isEmpty() ? "" : t(opt.backend().keyHint())));

        // 模型那一栏叫什么由服务商自己说——豆包那一栏装的是资源档,叫"模型"读着就不对
        String modelLabel = opt.hasModelLabel() ? opt.modelFieldLabel() : t(ModLanguageData.Keys.GUI_SETTINGS_MODEL);
        modelIds = new ArrayList<>(opt.models());
        modelPick = null;
        modelField = null;
        if (!opt.backend().takesModel()) {
            model = "";
        } else if (!modelIds.isEmpty() && !customModel) {
            List<String> items = new ArrayList<>(modelIds);
            items.add(t("numen.settings.custom_model"));
            int sel = Math.max(0, modelIds.indexOf(model));
            model = modelIds.get(sel);
            modelPick = ui.add(new Dropdown(items, sel, this::onModelPicked).row(modelLabel, PageKit.ROW_PAD_X, RowPlace.MIDDLE));
        } else {
            modelField = ui.add(new TextField(model, v -> model = v));
        }

        baseUrlField = ui.add(new TextField(baseUrl, v -> baseUrl = v).placeholder(opt.defaultBaseUrl()));

        micIds = new ArrayList<>();
        List<String> micNames = new ArrayList<>();
        micIds.add("");
        micNames.add(t(ModLanguageData.Keys.STT_MIC_DEFAULT));
        for (String name : MicrophoneManager.deviceNames()) {
            micIds.add(name);
            micNames.add(name);
        }
        micPick = ui.add(new Dropdown(micNames, Math.max(0, micIds.indexOf(mic)),
                i -> mic = micIds.get(Mth.clamp(i, 0, micIds.size() - 1))).row(t(ModLanguageData.Keys.STT_MICROPHONE), PageKit.ROW_PAD_X, RowPlace.ONLY));
    }

    @Override protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
        SttProviders.Option opt = SttProviders.byId(provider);
        int gx = bodyX(), gw = bodyW();
        int right = gx + gw - PageKit.ROW_PAD_X;
        int fw = Math.max(40, Math.min(FIELD_W, gw - 2 * PageKit.ROW_PAD_X - LABEL_MIN_W));
        int cy = scroll(f, scroller, footTop());

        // 识别服务一组
        int serviceTop = cy;
        int providerY = cy;
        cy += PageKit.ROW_H;
        cy += fieldRow(f, gx, cy, gw, t(ModLanguageData.Keys.GUI_SETTINGS_API_KEY), keyField, right - fw, fw, RowPlace.MIDDLE);
        int modelY = cy;
        if (modelPick != null) {
            cy += PageKit.ROW_H;
        } else if (modelField != null) {
            // 有预设的服务商:输入框右边一枚回预设的钮
            int back = modelIds.isEmpty() ? 0 : PageKit.ICON_BUTTON + 2;
            cy += fieldRow(f, gx, cy, gw, opt.hasModelLabel() ? opt.modelFieldLabel() : t(ModLanguageData.Keys.GUI_SETTINGS_MODEL),
                    modelField, right - fw, fw - back, RowPlace.MIDDLE);
            if (back > 0) {
                PageKit.iconButton(f, "stt:presets", right - PageKit.ICON_BUTTON + 4, modelY + (PageKit.ROW_H - PageKit.ICON_BUTTON) / 2,
                        "down", null, this::onModelBackToPresets);
            }
        }
        cy += fieldRow(f, gx, cy, gw, t(ModLanguageData.Keys.GUI_SETTINGS_BASE_URL), baseUrlField, right - fw, fw, RowPlace.LAST);
        int serviceBottom = cy;

        // 这台电脑的麦克风:另一组
        cy += PageKit.GROUP_GAP;
        int micY = cy;
        cy += PageKit.ROW_H;

        providerPick.setBounds(gx, providerY, gw, PageKit.ROW_H);
        if (modelPick != null) modelPick.setBounds(gx, modelY, gw, PageKit.ROW_H);
        micPick.setBounds(gx, micY, gw, PageKit.ROW_H);
        boolean modal = ui.hasOverlay();
        ui.renderContent(f.surface(), c, modal ? -10000 : mouseX, modal ? -10000 : mouseY, clock());
        PageKit.groupFrame(f, gx, serviceTop, gw, serviceBottom - serviceTop);
        PageKit.groupFrame(f, gx, micY, gw, cy - micY);
        scroller.end(f, cy + 10);

        int by = foot(f);
        PageKit.primary(f, "stt:save", gx + gw - SAVE_W, by, SAVE_W, FOOT_BUTTON_H, t(ModLanguageData.Keys.GUI_SETTINGS_SAVE), true, this::save);
        saved.setBounds(gx, by + 1, gw - SAVE_W - 8, 16);
        fixedUi.render(f.surface(), c, mouseX, mouseY, clock());
        ui.renderOverlayLayer(f.surface(), c, mouseX, mouseY, clock());
    }

    /** 一行名字加一个输入框:框的左缘在 {@code fx}、宽 {@code fw},{@code place} 是这一行在组里的位置。返回行高。 */
    private int fieldRow(Frame f, int gx, int cy, int gw, String label, TextField field, int fx, int fw, RowPlace place) {
        int h = PageKit.row(f, gx, cy, gw, label, null, gx + gw - PageKit.ROW_PAD_X - fx, place);
        field.setBounds(fx, NumenStyle.centerIn(cy, h, NumenStyle.CONTROL_H), fw, NumenStyle.CONTROL_H);
        return h;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (!built()) return false;
        if (ui.hasOverlay()) return ui.mouseClicked(mx, my, button);
        return button == 0 && inScroll(my, footTop()) && ui.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double amount) { return built() && ui.mouseScrolled(mx, my, amount); }
    @Override public boolean keyPressed(int keyCode, int modifiers) { return built() && ui.keyPressed(keyCode, modifiers); }
    @Override public boolean charTyped(char ch) { return built() && ui.charTyped(ch); }

    @Override public boolean back() {
        // 下拉开着:Esc 只收它
        return built() && ui.hasOverlay() && ui.keyPressed(KeyCodes.ESCAPE, 0);
    }

    /** 换服务商:模型与基址跟着换成该商预设(仍可改);没有预设的直接自由输入。 */
    private void onProviderPicked(int index) {
        String id = providerIds.get(Mth.clamp(index, 0, providerIds.size() - 1));
        if (id.equals(provider)) return;
        provider = id;
        SttProviders.Option o = SttProviders.byId(id);
        key = savedKey(o);   // 各家的 key 各存各的
        customModel = o.models().isEmpty();
        model = o.defaultModel();
        baseUrl = o.defaultBaseUrl();
        host.rebuild();
    }

    private void onModelPicked(int index) {
        if (index >= modelIds.size()) {   // 末项 = 自定义…
            customModel = true;
            model = "";
            host.rebuild();
            return;
        }
        model = modelIds.get(index);
    }

    private void onModelBackToPresets() {
        customModel = false;
        model = modelIds.isEmpty() ? "" : modelIds.get(0);
        host.rebuild();
    }

    /** 这家识别服务在这台电脑钥匙串里的 key;没存过是空串。 */
    private static String savedKey(SttProviders.Option provider) {
        String saved = ClientMachines.get().keychain().get(provider.keyService());
        return saved == null ? "" : saved;
    }

    private void save() {
        ISttSettings cfg = ClientServices.STT;
        cfg.setSttProvider(provider);
        ClientMachines.get().keychain().put(SttProviders.byId(provider).keyService(), key.trim());
        cfg.setSttModel(model.trim());
        cfg.setSttBaseUrl(baseUrl.trim());
        cfg.setSttMicrophone(mic);
        cfg.save();
        saved.show(InlineAlert.Severity.SUCCESS, t(ModLanguageData.Keys.GUI_SETTINGS_SAVED), 2_500);
    }

    private static String t(String key) {
        return I18n.get(key);
    }
}
