package com.dwinovo.numen.plugins.minecraft.pathing.benchmark;

import com.dwinovo.numen.plugins.minecraft.pathing.search.SearchClock;

/**
 * 搜索的表,外加读一件搜索想了多久:预演({@link Rehearsal})把这个读数当作这件搜索的结论晚到了多少刻。
 * 一件搜索在一个线程上跑完,里面可以开不止一次表(先按不改地形搜一遍、再按原规格搜一遍),想了多久是几次的合计。
 */
interface Metered extends SearchClock {

    /** 上次读过之后开过的表合计想了多少纳秒;读完清零,下一件搜索从零记。 */
    long take();
}
