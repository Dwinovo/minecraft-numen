package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.Label;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * MCP 服务器的编辑表单——NumenUI 版的瓤:名称 + 地址 + 请求头 + 密钥用的服务名。名称/地址留空是内联校验错误;
 * spec 组装(请求头解析)留在宿主。
 */
import com.dwinovo.numen.api.data.ModLanguageData;

public final class McpFormPanel {

    /** 表单草稿。 */
    public static final class Draft {
        public String name = "";
        public String url = "";
        /** 请求头,一行写完:{@code "Name: Value; Name2: Value2"}。 */
        public String headers = "";
        /** 这台服务器用钥匙串里哪个服务的 key(作为 Bearer 带上);空 = 不带。 */
        public String service = "";
    }

    private final UiRoot ui = new UiRoot();
    private final Consumer<Draft> onSave;
    private final Runnable onCancel;
    /** 删掉正在改的这一条;新建时是 {@code null}。 */
    private final Runnable onDelete;

    private Draft draft = new Draft();
    private TextField nameField, urlField;

    public McpFormPanel(Consumer<Draft> onSave, Runnable onCancel, Runnable onDelete) {
        this.onSave = onSave;
        this.onCancel = onCancel;
        this.onDelete = onDelete;
        Minecraft mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(),
                s -> mc.keyboardHandler.setClipboard(s));
        // 文本编辑交给真 EditBox(只收事件、不自绘),画面仍归 NumenUI。
        // 这是输入法辅助模组能认出这些框的前提——见 McTextInput。
        ui.setInputFactory(com.dwinovo.numen.api.client.ui.mc.McTextInput.factory());
    }

    /** 载入待编辑的草稿(新建=空草稿;编辑=从 spec 拷来)。宿主随后 build。 */
    public void open(Draft d) {
        this.draft = d;
    }

    public void build(int x, int y, int w, int h) {
        ui.clear();

        int ry = y;
        Label nameLabel = labelWidget(x, ry, "numen.mcp.form_name");
        ry += NumenStyle.LABEL_PITCH;
        nameField = ui.add(new TextField(draft.name, v -> draft.name = v).placeholder("kfc").withLabel(nameLabel));
        nameField.setBounds(x, ry, w, NumenStyle.CONTROL_H);
        ry += NumenStyle.ROW_PITCH;

        ry = label(x, ry, "numen.mcp.form_url");
        urlField = ui.add(new TextField(draft.url, v -> draft.url = v).placeholder("https://example.com/mcp"));
        urlField.setBounds(x, ry, w, NumenStyle.CONTROL_H);
        ry += NumenStyle.ROW_PITCH;

        // 请求头 "Name: Value"(';' 分隔)
        ry = label(x, ry, "numen.mcp.form_header");
        TextField headersField = ui.add(new TextField(draft.headers, v -> draft.headers = v)
                .placeholder("Authorization: Bearer <token>"));
        headersField.setBounds(x, ry, w, NumenStyle.CONTROL_H);
        ry += NumenStyle.ROW_PITCH;

        // 要带 key 的服务器写它用钥匙串里哪个服务的 key(key 本身在 设置 → 模型配置 的钥匙串里存,不写在这里)
        ry = label(x, ry, "numen.mcp.form_service");
        TextField serviceField = ui.add(new TextField(draft.service, v -> draft.service = v)
                .placeholder("kfc"));
        serviceField.setBounds(x, ry, w, NumenStyle.CONTROL_H);

        DialogButtons.delete(ui, x, y, h, onDelete);
        DialogButtons.cancelSave(ui, x, y, w, h, onCancel, this::save);
    }

    // ---- 宿主转发面 ----

    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        ui.render(s, c, mouseX, mouseY, nowMs);
    }

    public boolean mouseClicked(double mx, double my, int button) {
        return ui.mouseClicked(mx, my, button);
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        return ui.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return ui.charTyped(ch);
    }

    // ---- 内部 ----

    private int label(int lx, int ly, String key) {
        labelWidget(lx, ly, key);
        return ly + NumenStyle.LABEL_PITCH;
    }

    /** 标签控件本体:会报错的字段用 withLabel 认领它(出错时自动让位)。 */
    private Label labelWidget(int lx, int ly, String key) {
        Label l = ui.add(new Label(t(key), Label.Role.SECONDARY));
        l.setBounds(lx, ly, 200, 9);
        return l;
    }

    private void save() {
        boolean ok = true;
        if (draft.name == null || draft.name.isBlank()) {
            nameField.setError(t(ModLanguageData.Keys.GUI_INLINE_REQUIRED));   // 校验错误内联在错误发生处
            ok = false;
        }
        if (draft.url == null || draft.url.isBlank()) {
            urlField.setError(t(ModLanguageData.Keys.GUI_INLINE_REQUIRED));
            ok = false;
        }
        if (ok) onSave.accept(draft);
    }

    private static String t(String key) {
        return Component.translatable(key).getString();
    }
}
