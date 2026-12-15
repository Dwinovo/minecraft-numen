package com.dwinovo.numen.plugins.kubejs;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gear.GearSource;
import com.dwinovo.numen.api.sdk.ApiFunction;
import dev.latvian.mods.rhino.util.HideFromJS;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 脚本里声明的一个插件:往门里登记什么,只是一串记录。登记({@link #setup})把它们按序交给{@code NumenPlugins.register}拿到的那扇门——
 * 和 Java 插件的 setup 一样;撤回之后重登(管理员关了再开)再交一遍,所以声明时就读好的东西(函数的描述)不依赖那扇门。
 *
 * <p>脚本能做的就是门能做的:函数、插件的说明、同伴事件、事件类型与发事件、"这只实体怎么样"的回答者、穿戴来源。动世界的事只能经函数里的
 * {@link ScriptCall} 受权的几个动作,身体做了什么照常报告给模型。
 */
public final class ScriptPlugin {

    private static final Map<String, CompanionEvent<?>> EVENTS = Map.of(
            "spawn", CompanionEvent.SPAWN,
            "remove", CompanionEvent.REMOVE,
            "death", CompanionEvent.DEATH,
            "abort", CompanionEvent.ABORT,
            "hurt", CompanionEvent.HURT,
            "run_started", CompanionEvent.RUN_STARTED,
            "run_ended", CompanionEvent.RUN_ENDED,
            "task_finished", CompanionEvent.TASK_FINISHED);

    private final String namespace;
    private final List<Consumer<NumenApi>> registrations = new ArrayList<>();
    /** 声明了的函数:登记({@link #setup})时一起交给门。 */
    private final List<ApiFunction> functions = new ArrayList<>();
    /** 这一次登记拿到的门;发事件用它(撤回之后它过期,发事件就抛)。 */
    private volatile NumenApi door;
    private Throwable failure;

    ScriptPlugin(String namespace) {
        this.namespace = namespace;
    }

    /**
     * 一个函数:{@code declare} 里写它的描述和执行体({@link ScriptFn}),直接挂在这个插件的名字空间下。说明必填(模型读的就是它)。
     *
     * @throws IllegalArgumentException 描述不全:没写说明、参数没写说明、没写执行体;名字已经声明过
     */
    public void fn(String name, Consumer<ScriptFn> declare) {
        ScriptFn fn = new ScriptFn(namespace, name);
        declare.accept(fn);
        ApiFunction built = fn.build();
        if (functions.stream().anyMatch(declared -> declared.name().equals(name))) {
            throw new IllegalArgumentException("the plugin " + namespace + " declares the function " + name + " twice");
        }
        if (functions.isEmpty()) {
            registrations.add(numen -> numen.api(List.copyOf(functions)));
        }
        functions.add(built);
    }

    /**
     * 这个插件的说明(Markdown):它是干什么的、函数怎么配合、一两个例子。她的上下文里只有名字空间,要用时经 {@code ApiSearch} 读到它。
     * 不强制写。
     */
    public void guide(String markdown) {
        registrations.add(numen -> numen.guide(markdown));
    }

    /**
     * 订阅同伴身上的事:{@code event} 是 spawn、remove、death、abort、hurt、run_started、run_ended、task_finished 之一。
     *
     * @throws IllegalArgumentException 没有这个事件
     */
    @SuppressWarnings("unchecked")
    public void on(String event, Consumer<Object> handler) {
        CompanionEvent<Object> known = (CompanionEvent<Object>) EVENTS.get(event);
        if (known == null) {
            throw new IllegalArgumentException("no companion event '" + event + "'; the events are "
                    + String.join(", ", EVENTS.keySet().stream().sorted().toList()));
        }
        registrations.add(numen -> numen.on(known, handler));
    }

    /** 登记一种事件。{@code alwaysUrgent}:发的时候怎么标都是急件(她不知道就会做错事的那种)。 */
    public void eventType(String type, boolean alwaysUrgent) {
        registrations.add(numen -> numen.registerEventType(type, alwaysUrgent));
    }

    /** 往她的收件箱发一条自己登记过的事件。 */
    public void emit(NumenPlayer companion, String type, Map<String, String> attrs, String text, boolean urgent) {
        NumenApi current = door;
        if (current == null) {
            throw new IllegalStateException("plugin '" + namespace + "' is not registered: it cannot emit events");
        }
        current.emit(companion, type, attrs, text, urgent);
    }

    /**
     * "这只实体怎么样"的一个回答者:声明它负责的字段、怎么读({@link ScriptDescriber}),标了 {@code everyTurn()} 的每一轮都出现在她的
     * {@code <state>} 里。一个字段只有一个主人,字段名带自己的前缀。
     *
     * @param name 回答者的名字:小写字母开头,小写字母、数字、下划线,一个问题里不重名
     * @throws IllegalArgumentException 描述不全
     */
    public void describeEntity(String name, Consumer<ScriptDescriber> declare) {
        ScriptDescriber describer = new ScriptDescriber(namespace);
        declare.accept(describer);
        var built = describer.build();
        registrations.add(numen -> numen.answer(Questions.ENTITY, name, built));
    }

    /**
     * 一种远程武器(枪、魔杖):{@code declare} 里写它怎么认、怎么准备、怎么射、弹道什么样({@link ScriptWeapon})。攻击任务像用弓一样用它,
     * 该不该打由权限层裁决。
     *
     * @throws IllegalArgumentException 描述不全
     */
    public void rangedWeapon(String name, Consumer<ScriptWeapon> declare) {
        ScriptWeapon weapon = new ScriptWeapon(name);
        declare.accept(weapon);
        var provider = weapon.build();
        registrations.add(numen -> numen.rangedWeapon(provider));
    }

    /** 一个穿戴来源:对象带 {@code slots(body)} 与 {@code kindsOf(body, stack)} 两个方法。 */
    public void gear(GearSource source) {
        registrations.add(numen -> numen.registerGear(source));
    }

    @HideFromJS
    void setup(NumenApi numen) {
        door = numen;
        registrations.forEach(registration -> registration.accept(numen));
    }

    @HideFromJS
    void failed(Throwable cause) {
        failure = cause;
    }

    @HideFromJS
    Throwable failure() {
        return failure;
    }

    @HideFromJS
    String namespace() {
        return namespace;
    }
}
