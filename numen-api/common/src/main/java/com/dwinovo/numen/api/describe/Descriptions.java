package com.dwinovo.numen.api.describe;

import com.dwinovo.numen.api.Question;
import com.dwinovo.numen.api.entity.NumenPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 问一圈"这是什么":把一个问题登记着的回答者({@link Describer})挨个问一遍({@link Question#askAround}),各人说的字段合成一张表,
 * 按登记先后。Numen 的"看"和插件自己写的"看"问的是同一处。没人认得就是空表。字段名是回答者声明的,一个字段只有一个主人
 * ({@link Question#register}),所以合起来不会撞名。
 *
 * <p>只在服务端主线程上用。
 */
public final class Descriptions {

    private Descriptions() {}

    /**
     * 全问一遍:这道题登记着的每个回答者都问。
     *
     * @param question 问的是哪一种东西({@link com.dwinovo.numen.api.Questions#BLOCK}、{@link com.dwinovo.numen.api.Questions#ENTITY}、
     *                 {@link com.dwinovo.numen.api.Questions#ITEM})
     * @param target   看的是谁
     * @return 字段名到值,脚本的普通值
     */
    public static <T> Map<String, Object> of(Question<Describer<T>> question, NumenPlayer her, T target) {
        return ask(question, her, target, describer -> true);
    }

    /**
     * 只问标了"每一轮"的回答者({@link Describer#isEveryTurn}):每一轮挂给她看的那几样。其余同 {@link #of}。
     */
    public static <T> Map<String, Object> everyTurn(Question<Describer<T>> question, NumenPlayer her, T target) {
        return ask(question, her, target, Describer::isEveryTurn);
    }

    private static <T> Map<String, Object> ask(Question<Describer<T>> question, NumenPlayer her, T target,
                                               Predicate<Describer<T>> asked) {
        Map<String, Object> out = new LinkedHashMap<>();
        question.askAround(describer -> asked.test(describer) ? describer.describe(her, target) : null,
                (name, said) -> out.putAll(said));
        return Collections.unmodifiableMap(out);
    }

    /** 这道题此刻登记着的回答者声明的字段,按登记先后。 */
    public static List<Describer.Field> declared(Question<? extends Describer<?>> question) {
        List<Describer.Field> out = new ArrayList<>();
        question.answerers().values().forEach(describer -> out.addAll(describer.fields()));
        return out;
    }
}
