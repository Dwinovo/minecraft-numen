package com.dwinovo.numen.api;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.sdk.Binder;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 一个问题:出题的一方定下"我要问什么"({@code T} 是回答者的样子),谁懂谁经 {@link NumenApi#answer} 登记一个回答者,出题的一方要用时
 * 拿着这个常量问一圈({@link #answerers})。各家模组没有共同的父类,"认出它是哪个类再解析"答不了的事都这样问(control 0020)。
 *
 * <h2>为什么是常量而不是一个问题一个登记方法</h2>
 * 一个问题一个方法的话,每加一个问题就得改一次门的形状;而这里加问题只是多一个常量,{@code answer(…)} 一个字不用动(同
 * {@link CompanionEvent})。插件自己也能出题:在自己的类里放一个常量,别的插件拿它登记回答者。
 *
 * <h2>回答者有名字</h2>
 * 每个回答者登记时带一个名字,一个问题里不重名(写法同函数名、选项名),出错时日志点的是它。
 *
 * <p>订阅用的是常量本身,{@code id} 只用于日志与排错。回答者按登记先后排;出题的一方定这个先后算不算数(挨个都问,或第一个答得上的
 * 算数)。一个回答者出错不该连累别的回答者,也不该连累正在做的事:问一圈只有一处({@link #askAround}),逐个隔离。
 *
 * <h2>回答者声明的字段</h2>
 * 回答者说的话是出题一方结果里的字段时(实体的血量、方块的硬度),一个字段只能有一个主人:登记时回答者交出它负责的字段名,
 * 已有别的回答者占着、或出题的一方自己占着({@code taken},指认用的那几项),登记就是错。字段名与回答者的名字无关,回答者的名字
 * 只管不重名与日志里点它。
 *
 * @param <T> 回答者的类型
 */
public final class Question<T> {

    private final String id;
    /** 出题的一方自己占着的字段名:回答者声明不了。 */
    private final Set<String> taken;
    /** 一个回答者负责的字段名;不说字段的题是空表。 */
    private final Function<T, ? extends Collection<String>> fieldsOf;
    /** 名字到回答者,按登记先后;读写都锁它。 */
    private final Map<String, T> answerers = new LinkedHashMap<>();
    /** 登记表变过几次;只在锁里加,任何线程可读。 */
    private volatile long revision;

    private Question(String id, Set<String> taken, Function<T, ? extends Collection<String>> fieldsOf) {
        this.id = id;
        this.taken = Set.copyOf(taken);
        this.fieldsOf = fieldsOf;
    }

    /**
     * 出一道题。放进一个 {@code static final} 常量里,登记与提问都用它。
     *
     * @param id 写进日志的名字;插件出的题带上自己的名字空间({@code mymod:item_namer})
     */
    public static <T> Question<T> of(String id) {
        return of(id, Set.of(), answerer -> Set.of());
    }

    /**
     * 出一道题,回答者说的话是出题一方结果里的字段:每个回答者交出它负责的字段名({@code fieldsOf}),一个字段只有一个主人,
     * 出题的一方自己占着的名字({@code taken},指认用的那几项)回答者声明不了。
     *
     * @param taken    回答者不能声明的字段名
     * @param fieldsOf 一个回答者负责哪几个字段
     */
    public static <T> Question<T> of(String id, Set<String> taken, Function<T, ? extends Collection<String>> fieldsOf) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("a question needs an id");
        }
        return new Question<>(id, taken, Objects.requireNonNull(fieldsOf, "fieldsOf"));
    }

    public String id() {
        return id;
    }

    /** 此刻登记着的回答者:名字到回答者,按登记先后。 */
    public Map<String, T> answerers() {
        synchronized (answerers) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(answerers));
        }
    }

    /**
     * 登记表的版本:每登记一个回答者、每撤回一个回答者都加一。记着问来的答案的一方凭它知道该不该重问——
     * 读到的版本和算那份答案时不一样,答案就作废。
     */
    public long revision() {
        return revision;
    }

    /**
     * 登记一个回答者,交回只撤这一条的句柄。<b>Numen API 内部调用</b>,插件经 {@link NumenApi#answer}(那样登记才归在插件名下、
     * 随插件撤回)。
     *
     * @param name 回答者的名字:小写字母开头,小写字母、数字、下划线
     * @throws IllegalArgumentException 名字在脚本里写不出来,这个问题已经有一个同名的回答者,或它声明的字段写不出来、被出题的一方占着、
     *                                  已有别的回答者占着
     */
    public Handle register(String name, T answerer) {
        Objects.requireNonNull(answerer, "answerer");
        String bad = Binder.badName(name);
        if (bad != null) {
            throw new IllegalArgumentException("question " + id + ": the name of an answerer: " + bad);
        }
        Collection<String> fields = fieldsOf.apply(answerer);
        for (String field : fields) {
            String wrong = Binder.badName(field);
            if (wrong != null) {
                throw new IllegalArgumentException("question " + id + ": the field '" + field + "' of answerer '" + name
                        + "': " + wrong);
            }
            if (taken.contains(field)) {
                throw new IllegalArgumentException("question " + id + " keeps the name '" + field + "' for itself");
            }
        }
        synchronized (answerers) {
            if (answerers.containsKey(name)) {
                throw new IllegalArgumentException("question " + id + " already has an answerer named '" + name + "'");
            }
            for (String field : fields) {
                for (var other : answerers.entrySet()) {
                    if (fieldsOf.apply(other.getValue()).contains(field)) {
                        throw new IllegalArgumentException("question " + id + ": the field '" + field + "' is already "
                                + "answered by '" + other.getKey() + "'");
                    }
                }
            }
            answerers.put(name, answerer);
            revision++;
        }
        return Handle.once(() -> {
            synchronized (answerers) {
                // 只撤自己登记的那一个:这个名字撤掉之后别人可以再登记
                if (answerers.get(name) == answerer) {
                    answerers.remove(name);
                    revision++;
                }
            }
        });
    }

    /**
     * 问一圈:登记着的回答者按登记先后挨个问({@code ask}),问到的答案连同回答者的名字交给调用方的合并({@code merge});答案是
     * null 的(不认得、没话说)不交。一个回答者抛了异常只丢它那一条、记进日志(点它的名字与这道题,日志的这句话只有这一处),
     * 别的回答照常——问一圈的地方都经这里,各自只说怎么合。合并本身抛的不隔离:那是调用方的事。
     */
    public <R> void askAround(Function<T, R> ask, BiConsumer<String, R> merge) {
        askAround(id, answerers(), ask, merge);
    }

    /** 同 {@link #askAround(Function, BiConsumer)},问的是调用方手里的一份回答者(一次裁决的快照、测试指定的),{@code question} 是日志里的题名。 */
    public static <T, R> void askAround(String question, Map<String, T> answerers, Function<T, R> ask,
                                        BiConsumer<String, R> merge) {
        for (var answerer : answerers.entrySet()) {
            R said;
            try {
                said = ask.apply(answerer.getValue());
            } catch (RuntimeException e) {
                Constants.LOG.error("[numen] answerer '{}' of question {} failed; its answer is left out this time",
                        answerer.getKey(), question, e);
                continue;
            }
            if (said != null) {
                merge.accept(answerer.getKey(), said);
            }
        }
    }

    @Override
    public String toString() {
        return id;
    }
}
