package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.tool.Asking;
import com.dwinovo.numen.api.agent.tool.Questions;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.consent.ConsentMessage;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * 对话流里她等你答复的卡:许可与提问。怎么画、哪里能点、输入框与键号是零件 {@link AskCards} 的事;本类把一张许可、一次提问翻译成
 * 零件要的记录,把主人在卡上做的事接回许可与提问本身。
 */
final class ChatCards {

    /** 一张卡的来源。 */
    sealed interface Source permits Perm, Ask, Done {}

    /** 她等着主人点头的一件事(挂着的或答完了的)。 */
    record Perm(ConsentCards.Card card) implements Source {}

    /** 她此刻挂着的提问。 */
    record Ask(Asking asking) implements Source {}

    /** 一张已经收成一行的卡:记录里答过的提问。{@code key} 区分同一会话里的各张。 */
    record Done(String key, String text) implements Source {}

    /** 卡上的事接回它的来源:零件报出来的标识就是那张许可、那次提问本身。 */
    private static final AskCards.Listener EVENTS = new AskCards.Listener() {
        @Override
        public void deny(Object key, String reason) {
            ((ConsentCards.Card) key).answer(ConsentCards.DENY, reason);
        }

        @Override
        public void allowAlways(Object key) {
            ((ConsentCards.Card) key).answer(ConsentCards.ALLOW_REMEMBER, "");
        }

        @Override
        public void allowOnce(Object key) {
            ((ConsentCards.Card) key).answer(ConsentCards.ALLOW_ONCE, "");
        }

        @Override
        public void pick(Object key, int option) {
            ((Asking) key).pick(option);
        }

        @Override
        public void other(Object key, String text) {
            ((Asking) key).other(text);
        }

        @Override
        public void submit(Object key) {
            ((Asking) key).submit();
        }

        @Override
        public void next(Object key) {
            ((Asking) key).next();
        }

        @Override
        public void decline(Object key) {
            ((Asking) key).decline();
        }

        @Override
        public void back(Object key) {
            ((Asking) key).back();
        }
    };

    /** 她此刻挂着的提问(键号选项走它);没有 = null。 */
    private Asking live;
    private final AskCards part = new AskCards(EVENTS, () -> live == null ? null : question(live), HostThemeColors::current);

    ChatCards() {
        var mc = Minecraft.getInstance();
        part.inputRoot().setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        part.inputRoot().setInputFactory(McTextInput.factory());
    }

    /** 换会话或重置:状态都不要了。 */
    void reset() {
        part.reset();
    }

    void beginFrame(Asking liveAsking) {
        live = liveAsking;
        part.beginFrame();
    }

    /** 这张卡此刻占多高(含上下各 2 的外距)。 */
    int height(Frame f, Source src, int w) {
        return part.height(f, model(src), w);
    }

    void draw(Frame f, Source src, int x, int y, int w) {
        part.draw(f, model(src), x, y, w);
    }

    /** 有个卡片输入框在接字。 */
    boolean typing() {
        return part.typing();
    }

    boolean charTyped(char ch) {
        return part.charTyped(ch);
    }

    boolean keyPressed(int keyCode, int modifiers, boolean composerEmpty) {
        return part.keyPressed(keyCode, modifiers, composerEmpty);
    }

    /** 点在卡里的真输入框上返回 true;卡上别的可点处登记在画它的那个 {@link Frame} 里。 */
    boolean clickField(double mx, double my) {
        return part.clickField(mx, my);
    }

    // ---- 翻译 ----

    private static AskCards.Model model(Source src) {
        return switch (src) {
            case Perm p -> permission(p.card());
            case Ask a -> question(a.asking());
            case Done d -> new AskCards.Settled(d.key(), new AskCards.Summary("right", AskCards.Tone.OK, d.text(), ""));
        };
    }

    private static AskCards.Permission permission(ConsentCards.Card card) {
        return new AskCards.Permission(card, card.waiting(), icon(card), kind(card), ConsentMessage.summary(card), sub(card),
                I18n.get(ModLanguageData.Keys.CONSENT_DENY), I18n.get(ModLanguageData.Keys.CONSENT_ALLOW_REMEMBER),
                I18n.get(ModLanguageData.Keys.CONSENT_ALLOW), I18n.get(ModLanguageData.Keys.CARD_WHY_NOT), settled(card));
    }

    /** 许可答完(或没等到答复)之后那一行:拒绝是红叉与理由,允许是绿勾与种类,别的是一句结果。等着的卡不画这一行。 */
    private static AskCards.Summary settled(ConsentCards.Card c) {
        if (c.waiting()) return new AskCards.Summary("right", AskCards.Tone.MUTED, "", "");
        if (c.chosen() == ConsentCards.DENY) {
            return new AskCards.Summary("x", AskCards.Tone.ERR, I18n.get(ModLanguageData.Keys.CARD_DENIED),
                    c.note().isEmpty() ? "" : "\"" + c.note() + "\"");
        }
        if (c.chosen() >= 0) {
            return new AskCards.Summary("check", AskCards.Tone.OK,
                    I18n.get(c.chosen() == ConsentCards.ALLOW_REMEMBER ? ModLanguageData.Keys.CARD_ALLOWED_ALWAYS
                            : ModLanguageData.Keys.CARD_ALLOWED_ONCE), kind(c));
        }
        return new AskCards.Summary("right", AskCards.Tone.MUTED, ConsentMessage.result(c), "");
    }

    private static AskCards.Question question(Asking asking) {
        int total = asking.questions().size();
        String top = I18n.get(ModLanguageData.Keys.CARD_QUESTION)
                + (total > 1 ? " " + Math.min(asking.step() + 1, total) + "/" + total : "");
        var answers = asking.answers();
        List<String> review = new ArrayList<>();
        for (Questions.Answer ans : answers) review.add(ans.question() + " · " + ans.answer());
        AskCards.Summary done = new AskCards.Summary("right", AskCards.Tone.OK,
                answers.isEmpty() ? "" : answers.get(answers.size() - 1).answer(), "");
        // 核对那一步没有"当前这一题"
        Questions.Question q = asking.reviewing() ? null : asking.current();
        List<AskCards.Option> options = new ArrayList<>();
        if (q != null) {
            for (int i = 0; i < q.options().size(); i++) {
                Questions.Option o = q.options().get(i);
                options.add(new AskCards.Option(o.label(), o.description(), asking.picked(asking.step(), i)));
            }
        }
        return new AskCards.Question(asking, asking.open(), top, asking.reviewing(), I18n.get(ModLanguageData.Keys.QUESTION_REVIEW),
                review, I18n.get(ModLanguageData.Keys.QUESTION_SUBMIT), q == null ? "" : q.question(), options,
                I18n.get(ModLanguageData.Keys.CARD_OTHER), I18n.get(ModLanguageData.Keys.CARD_TELL_HER),
                q != null && q.multiSelect(), I18n.get(ModLanguageData.Keys.QUESTION_NEXT), done);
    }

    /** 许可卡抬头的种类名:第一件事的动词。 */
    private static String kind(ConsentCards.Card card) {
        var lines = card.request().lines();
        return lines.isEmpty() ? "" : I18n.get(ModLanguageData.Keys.CARD_KIND_PREFIX + lines.get(0).kind().word());
    }

    private static String icon(ConsentCards.Card card) {
        var lines = card.request().lines();
        if (lines.isEmpty()) return "q";
        return switch (lines.get(0).kind().word()) {
            case "break" -> "brk";
            case "place" -> "cube";
            case "use_block" -> "chest";
            case "attack" -> "sword";
            case "use_entity" -> "paw";
            case "drop" -> "take";
            case "use_item" -> "axe";
            default -> "chat";
        };
    }

    /** 说明一行:涉及的东西与数量,再接她给的缘由。 */
    private static String sub(ConsentCards.Card card) {
        var lines = card.request().lines();
        if (lines.isEmpty()) return "";
        List<String> things = new ArrayList<>();
        for (var line : lines) {
            things.add(line.name().getString() + (line.count() > 1 ? " ×" + line.count() : ""));
        }
        String cause = lines.get(0).cause().getString();
        return String.join(", ", things) + (cause.isEmpty() ? "" : " - " + cause);
    }
}
