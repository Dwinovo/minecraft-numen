package com.dwinovo.numen.api.sdk;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 摊平,写在 record 的一个组件上,两种:
 * <ul>
 *   <li>第一个组件是一个有类名的 record(可以是 {@code Optional} 的):它的字段摊进这一张表,它的类是这个类的父类——一只女仆是一只
 *       实体再加她的工作与设置({@code ---@class tlm.Maid: Entity});{@code Optional} 的没有时这张表里就没有那些字段。</li>
 *   <li>一个 {@code Map<String, Object>} 组件:它的每一项成为这张表的一个字段(值是脚本的普通值);读进来时,这个类不认的字段都收进它。
 *       一张表里的字段名不固定、由别处登记时用它({@link Asked})。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Flatten {
}
