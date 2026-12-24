package com.dwinovo.numen.plugins.ftbquests;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.ftb.mods.ftblibrary.util.TextComponentParser;
import dev.ftb.mods.ftblibrary.client.util.ClientTextComponentUtils;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.task.Task;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import org.apache.commons.lang3.text.translate.UnicodeUnescaper;

import java.util.List;
import java.util.Optional;

/**
 * 任务书里的一个对象(章节、任务、任务项、奖励)叫什么,以及书里的原文怎么变成文字——整个联动取名字只经这里。
 *
 * <p>FTB 自己的 {@code getTitle()} 在服务端那本书上只给原始标题的字面:写成 {@code {翻译键}} 的标题得到的是
 * {@code {翻译键}} 本身。所以按书在哪一侧分:客户端那本书交给 FTB 自己的 {@code getTitle()}(按玩家的语言解析);
 * 服务端那本书在这里算:
 * <ul>
 *   <li>写了原始标题:和别的原文一样经 {@link #text};</li>
 *   <li>没写:任务取它第一个任务项的名字(FTB 的 {@code getAltTitle} 在这里取的是任务项的 {@code getTitle()},
 *       服务端上是原始标题的字面,所以自己走一遍);其余对象用 FTB 的 {@code getAltTitle()},它在服务端可用。</li>
 * </ul>
 */
final class QuestNames {

    /** FTB 给正文里不是文字的行(图片、物品、流体)写的 JSON 带着这个键:画给人看的,没有文字可读。 */
    private static final String NOT_TEXT = "ftb:custom";

    private static final UnicodeUnescaper UNESCAPER = new UnicodeUnescaper();

    private QuestNames() {}

    /** 这个对象在这本书里的名字。 */
    static String of(QuestObjectBase object) {
        if (!object.getQuestFile().isServerSide()) {
            return object.getTitle().getString();
        }
        String raw = object.getRawTitle();
        return raw.isEmpty() ? untitled(object).getString() : text(object, raw);
    }

    /**
     * 书里的一段原文(标题、副标题、正文的一行)变成文字,顺序照 FTB Quests 自己的:还原 Unicode 转义,方括号或花括号包着的先当
     * JSON 试,不成再当富文本(明文、{@code &} 颜色码、{@code {翻译键}}、{@code {image:…}}、{@code {open_url:…}})。
     *
     * <p>FTB Quests 里做这件事的 {@code TextUtils.parseRawText} 交回的类型随它的版本变(2101.1.40 起是"一行内容",不是文字),
     * 不能对着它写。富文本那一步交给它背后 FTB Library 的解析器,各版本都是同一个样子:客户端那本书用
     * {@link ClientTextComponentUtils},{@code {翻译键}} 是主人的语言,图片没有文字;它走客户端的 {@code I18n},专用服务器上加载不了,
     * 所以服务端那本书用 {@link TextComponentParser},{@code {翻译键}} 按服务端的语言表翻译。
     *
     * @param owner 这段原文所在的对象:它的书定在哪一侧,JSON 解析要用那本书的注册表
     */
    static String text(QuestObjectBase owner, String raw) {
        String line = UNESCAPER.translate(raw);
        String trimmed = line.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]") || trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                JsonElement json = JsonParser.parseString(trimmed);
                if (json instanceof JsonObject content && content.has(NOT_TEXT)) {
                    return "";
                }
                Optional<Component> written = ComponentSerialization.CODEC.parse(
                        owner.holderLookup().createSerializationContext(JsonOps.INSTANCE), json).result();
                if (written.isPresent()) {
                    return written.get().getString();
                }
            } catch (JsonParseException richText) {
                // 方括号、花括号开头结尾的富文本({翻译键} 就是),不是 JSON
            }
        }
        Component rich = owner.getQuestFile().isServerSide()
                ? TextComponentParser.parse(line, Component::translatable)
                : ClientTextComponentUtils.parse(line);
        return rich.getString();
    }

    /** 没写标题时的默认名。 */
    private static Component untitled(QuestObjectBase object) {
        if (object instanceof Quest quest) {
            List<Task> tasks = quest.getTasksAsList();
            if (!tasks.isEmpty()) {
                return Component.literal(of(tasks.getFirst()));
            }
        }
        return object.getAltTitle();
    }
}
