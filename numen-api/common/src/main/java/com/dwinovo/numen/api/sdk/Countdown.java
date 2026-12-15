package com.dwinovo.numen.api.sdk;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 写在 record 的一个整数组件上({@code int} 或 {@code Optional<Integer>},record 可以套在回答者声明的 record 里任何一层,比如列表里每个效果):
 * 这个字段的值自己逐刻在变(效果还剩多久),组件里放<b>剩下的刻数</b>,写进结果时由引擎换成整秒({@link Countdowns#seconds})。
 * 字段名照模型读到的写(秒):{@code secondsLeft}。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Countdown {
}
