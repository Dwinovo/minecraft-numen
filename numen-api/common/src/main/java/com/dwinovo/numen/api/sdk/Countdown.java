package com.dwinovo.numen.api.sdk;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 写在回答者声明的 record 的组件上({@link com.dwinovo.numen.api.describe.Describer}):这个字段的值自己逐刻在变(效果还剩多久),
 * 回答者交的是剩下的刻数。声明里带着这个记号,逐刻比较的一方才知道它该按"到期的那一刻"比,而不是每一刻都算变了。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Countdown {
}
