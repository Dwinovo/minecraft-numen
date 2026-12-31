package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import net.minecraft.client.resources.language.I18n;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.Label;
import com.dwinovo.numen.api.client.ui.widget.MultilineTextField;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 人格的编辑表单——NumenUI 版的瓤:名称单行 + 正文多行编辑器
 * ({@link MultilineTextField}:软换行/选区/拖选/剪贴板/滚动)占满剩余高度。
 * 名称即文件名,正文是自由 Markdown;两者留空都是内联校验错误。
 * 编辑的是 {@link Draft} 草稿,保存才落盘(与旧表单同语义)。
 */
public final class PersonaFormPanel {

    /** 表单草稿(id 由宿主管理;名称即 persona/ 目录里的文件名)。 */
    public static final class Draft {
        public String name = "";
        public String text = "";
    }

    private final UiRoot ui = new UiRoot();
    private final BiConsumer<Draft, Consumer<String>> onSave;
    private final Runnable onCancel;
    /** 删掉正在改的这一条;新建时是 {@code null}。 */
    private final Runnable onDelete;

    private Draft draft = new Draft();
    private TextField nameField;
    private MultilineTextField textArea;

    public PersonaFormPanel(BiConsumer<Draft, Consumer<String>> onSave, Runnable onCancel, Runnable onDelete) {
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

    /** 载入待编辑的草稿(新建=空草稿;编辑=从条目拷来)。宿主随后 build。 */
    public void open(Draft d) {
        this.draft = d;
    }

    public void build(int x, int y, int w, int h) {
        ui.clear();

        int ry = y;
        Label nameLabel = ui.add(new Label(t("numen.persona.form_name"), Label.Role.SECONDARY));
        nameLabel.setBounds(x, ry, 200, 9);
        ry += NumenStyle.LABEL_PITCH;
        nameField = ui.add(new TextField(draft.name, v -> draft.name = v)
                .placeholder(I18n.get(ModLanguageData.Keys.PERSONA_NAME_PLACEHOLDER))
                .withLabel(nameLabel));
        nameField.setBounds(x, ry, w, NumenStyle.CONTROL_H);
        ry += NumenStyle.ROW_PITCH;

        Label textLabel = ui.add(new Label(t("numen.persona.form_text"), Label.Role.SECONDARY));
        textLabel.setBounds(x, ry, 140, 9);
        ry += NumenStyle.LABEL_PITCH;
        // 正文占满剩余高度(编辑器自带滚动),底部留出按钮行。
        textArea = ui.add(new MultilineTextField(draft.text, v -> draft.text = v)
                .placeholder(t("numen.persona.text_placeholder"))
                .withLabel(textLabel));
        textArea.setBounds(x, ry, w, NumenStyle.footerTop(y, h) - NumenStyle.HEADER_GAP - ry);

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

    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        return ui.mouseDragged(mx, my, dx, dy);   // 正文拖选
    }

    public boolean mouseReleased(double mx, double my, int button) {
        return ui.mouseReleased(mx, my, button);
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        return ui.mouseScrolled(mx, my, delta);   // 正文编辑器自带滚动
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        return ui.keyPressed(keyCode, modifiers);
    }

    public boolean charTyped(char ch) {
        return ui.charTyped(ch);
    }

    // ---- 内部 ----

    private void save() {
        boolean ok = true;
        if (!PersonaLibrary.validName(draft.name)) {
            nameField.setError(draft.name.isBlank() ? t(ModLanguageData.Keys.GUI_INLINE_REQUIRED)
                    : I18n.get(ModLanguageData.Keys.PERSONA_INVALID_NAME, PersonaLibrary.MAX_FILE_NAME_BYTES));
            ok = false;
        }
        if (!PersonaLibrary.validText(draft.text)) {
            textArea.setError(draft.text.isBlank() ? t(ModLanguageData.Keys.GUI_INLINE_REQUIRED)
                    : I18n.get(ModLanguageData.Keys.PERSONA_INVALID_TEXT, PersonaLibrary.MAX_BYTES / 1024));
            ok = false;
        }
        if (ok) onSave.accept(draft, nameField::setError);
    }

    private static String t(String key) {
        return Component.translatable(key).getString();
    }
}
