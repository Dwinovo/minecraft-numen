package com.dwinovo.numen.api.platform;

import java.util.function.Consumer;

/**
 * 寻路的几条口径,由内容侧(Numen 的寻路模块)在启动时注册进来,引擎在服务器起来时按服主的设置设一遍。
 *
 * <p>为什么要有这一层:设置住在引擎({@code ServerSettings}),口径住在寻路模块({@code Semantics}),而引擎按
 * 模块层级不能引用寻路。内容侧两边都看得见,于是把实现挂在这里,引擎只认这一个接口。
 *
 * <p>线程:服务端主线程。
 */
public final class PathingPolicy {

    /** 耕地算不算易碎(踩了会踩坏田地)。没注册时什么都不做。 */
    public static volatile Consumer<Boolean> farmlandFragile = fragile -> {};

    private PathingPolicy() {
    }
}
