package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.client.data.ClientNumenState;
import com.dwinovo.numen.api.mind.DoingText;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "她在干什么"翻成当前语言的话,界面里说这件事的唯一一处:头顶气泡、近况那一行、对话里她身体自己做的事都用它。
 * 一句话是语言键加现场的词({@link LoopStatus.Doing}、{@link Activity});怎么说是 {@link DoingText} 的规矩,
 * 这里回答客户端这一头的两件事:哪些键有译文,和现场的词里写着的实体种类在当前语言里叫什么。
 */
public final class ActivityWords {

    /** 词里的一个注册名。 */
    private static final Pattern REGISTRY_NAME = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_/.-]+");

    private ActivityWords() {}

    public static String text(LoopStatus.Doing doing) {
        LoopStatus.Doing local = new LoopStatus.Doing(doing.key(), doing.args().stream().map(ActivityWords::kindsNamed).toList());
        // 工具那一句里写给模型的身份,给人看时读成名字(和面板里的步骤同一个口径)
        return ChatDisplayModes.current().toolText(DoingText.of(local, net.minecraft.locale.Language.getInstance()::has).getString());
    }

    public static String text(Activity activity) {
        return text(new LoopStatus.Doing(activity.key(), activity.args()));
    }

    /**
     * 她此刻在干什么,说成一句;没有具体的事是 null。本能独占着身体时说的是本能在做的那件事——身体此刻在它手里,
     * 循环手上的活停着等它——否则是循环手上那件事。
     */
    public static String now(UUID her) {
        BodyHold held = ClientNumenState.hold(her);
        if (held != null) {
            return text(held.activity());
        }
        LoopStatus.Doing doing = ClientCompanions.get(her).map(view -> view.status().activity()).orElse(null);
        return doing == null ? null : text(doing);
    }

    /** 一个词里写着的实体种类(注册名,如 {@code minecraft:zombie})读成它在当前语言里的名字;不是实体种类的原样留着。 */
    private static String kindsNamed(String word) {
        return REGISTRY_NAME.matcher(word).replaceAll(found -> {
            Identifier id = Identifier.tryParse(found.group());
            return Matcher.quoteReplacement(id == null ? found.group() : BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                    .map(kind -> kind.getDescription().getString()).orElse(found.group()));
        });
    }
}
