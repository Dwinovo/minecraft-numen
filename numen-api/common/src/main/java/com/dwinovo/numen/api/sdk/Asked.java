package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.describe.Subject;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 写在 {@link Flatten} 的 {@code Map<String, Object>} 组件上:这张表里摊平进来的是问一圈({@link Subject#question})得到的字段。
 * 签名里这个类于是多出那道题此刻登记着的每个回答者声明的字段(都可以没有:这一只实体、这一格方块不一定有),
 * 回答者多登记一个,存根里就多这几个字段,这个类一个字不改。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Asked {

    /** 问的是哪一种东西。 */
    Subject value();
}
