package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.Questions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 给模型看的实体身份,<b>只有这一种</b>:{@code 种类@短码}({@code zombie@3f9a1c}),玩家(包括别的同伴)也一样({@code player@ab12cd})。
 * 生成与解析都只在这里,工具、事件、运行期状态各处不另写一份。
 *
 * <p>身份是每只实体都有的(它的 UUID),所以这里自己给;它叫什么没有共同的出处(玩家的名字、命名牌、模组的实体自己的名字),
 * 所以去问({@link #name}),谁认得谁回答。名字只是给模型和人读的附加信息,可以重名、可以改,不是身份({@link #shown})。
 *
 * <p>短码是实体 UUID 的前 {@value #CODE_LENGTH} 位小写十六进制:跨重启、跨区块卸载不变,不像运行期编号会发给别的东西。种类只供阅读,
 * 认实体时不参与匹配;6 位在同一层世界里偶有撞码({@link #find} 说"撞了",并列出是哪几只),不靠它猜。
 *
 * <p>线程:服务端主线程。
 */
public final class EntityLabel {

    /** 短码长 {@value} 位:模型抄得起、一层世界里通常不撞。 */
    public static final int CODE_LENGTH = 6;

    private static final Pattern LABEL = Pattern.compile("([a-z0-9_./-]+)@([0-9a-f]{" + CODE_LENGTH + "})");

    private EntityLabel() {}

    /** 这个 UUID 的短码。 */
    public static String code(UUID uuid) {
        return uuid.toString().substring(0, CODE_LENGTH);
    }

    /** 这只实体的身份:{@code 种类@短码}。 */
    public static String of(Entity entity) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath() + "@" + code(entity.getUUID());
    }

    /**
     * 这只实体叫什么:问一圈登记着的回答者({@link Questions#ENTITY_NAME}),谁认得谁说;没人说是空串。几个回答者说的不是同一个名字时
     * 这里不挑,都写上,按登记先后用 {@code " / "} 隔开。一个回答者抛了异常只丢它那一条、记进日志(点它的名字),别的回答照常。
     */
    public static String name(Entity entity) {
        List<String> said = new ArrayList<>(1);
        for (var answerer : Questions.ENTITY_NAME.answerers().entrySet()) {
            try {
                String name = answerer.getValue().name(entity);
                if (name != null && !name.isBlank() && !said.contains(name)) {
                    said.add(name);
                }
            } catch (RuntimeException e) {
                Constants.LOG.error("[numen] answerer '{}' of question {} failed; what it knows is left out this time",
                        answerer.getKey(), Questions.ENTITY_NAME.id(), e);
            }
        }
        return String.join(" / ", said);
    }

    /** 写给模型读的样子:身份,有名字的再带上名字({@code wolf@3f9a1c (Buddy)});名字不是身份,点名只认身份。 */
    public static String shown(Entity entity) {
        return written(of(entity), name(entity));
    }

    /** 同上,给只知道 UUID 的玩家(不在线的主人、联系人):名字由知道的一方给,查不到就只写身份。 */
    public static String shown(UUID player, String name) {
        return written("player@" + code(player), name);
    }

    /** 一个身份带上名字的写法({@code 身份 (名字)},没有名字就只有身份),只在这一处;名字已经问到手的时候用。 */
    public static String written(String id, String name) {
        return name == null || name.isEmpty() ? id : id + " (" + name + ")";
    }

    private static final Pattern SHOWN_PLAYER = Pattern.compile(
            "(player@([0-9a-f]{" + CODE_LENGTH + "}))(?: \\((.*)\\))?");

    /** {@link #shown(UUID, String)} 写的一位玩家读回来的样子:身份({@code player@短码})、短码、名字(没带名字是空串)。 */
    public record ShownPlayer(String id, String code, String name) {}

    /** 读 {@link #shown(UUID, String)} 写的那种;不是这种写法是 {@code null}。写与读都只在这个类里。 */
    public static ShownPlayer readShown(String text) {
        java.util.regex.Matcher m = text == null ? null : SHOWN_PLAYER.matcher(text);
        return m == null || !m.matches() ? null : new ShownPlayer(m.group(1), m.group(2), m.group(3) == null ? "" : m.group(3));
    }

    private static final Pattern WRITTEN = Pattern.compile("\\b(" + LABEL.pattern() + ")(?: \\(([^)]*)\\))?");

    /**
     * 给人看的地方用:身份是写给模型点名的,人读的只有名字。一段文字里写着的每个身份(连同紧跟着的那个括号)换成人读的字:
     * {@code nameOf} 认得的用它给的名字;它不认得(给 {@code null})而文字里带着名字的,用带着的那个;都没有就只留种类
     * ({@code zombie@3f9a1c} 读作 {@code zombie})。
     */
    public static String named(String text, java.util.function.UnaryOperator<String> nameOf) {
        Matcher m = WRITTEN.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = nameOf.apply(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(name != null ? name : m.group(4) != null ? m.group(4) : m.group(2)));
        }
        return m.appendTail(out).toString();
    }

    /** 这段文字符合身份的格式 {@code kind@6位十六进制};对不对得上某一只是 {@link #find} 的事。 */
    public static boolean valid(String text) {
        return LABEL.matcher(text).matches();
    }

    /** 找的结果:恰一只、一只都没有、或者撞了码。 */
    public sealed interface Match<T> {

        /** 恰一只。 */
        record Found<T>(T entity) implements Match<T> {}

        /** 一只都没有。 */
        record None<T>() implements Match<T> {}

        /** 好几只同码,按发现顺序。 */
        record Ambiguous<T>(List<T> candidates) implements Match<T> {}
    }

    /** 按命中的个数分类:0 没有、1 就是它、多个是撞码。 */
    static <T> Match<T> classify(List<T> hits) {
        return switch (hits.size()) {
            case 0 -> new Match.None<>();
            case 1 -> new Match.Found<>(hits.get(0));
            default -> new Match.Ambiguous<>(List.copyOf(hits));
        };
    }

    /**
     * 这个身份此刻是这一层世界里已加载的哪一只(玩家也在内)。按短码精确匹配,种类前缀不参与。
     *
     * @param label 通过 {@link #valid} 的身份
     */
    public static Match<Entity> find(ServerLevel level, String label) {
        Matcher parsed = LABEL.matcher(label);
        if (!parsed.matches()) {
            throw new IllegalArgumentException("not an entity id: " + label);
        }
        String code = parsed.group(2);
        List<Entity> hits = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (!e.isRemoved() && code(e.getUUID()).equals(code)) {
                hits.add(e);
            }
        }
        return classify(hits);
    }
}
