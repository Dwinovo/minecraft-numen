package com.dwinovo.numen.api.gametest;

/**
 * 光照线程手里还有没有活:这一代的光照引擎没有"等这个区块前面排的任务都算完"的接口,由
 * {@link com.dwinovo.numen.api.gametest.mixin.inject.LightEngineQueueMixin} 给它数一数排进去还没跑的任务。
 */
public interface LightEngineQueue {

    /** 排进光照线程的任务都跑完了,线程也没有在算、没有待算的光。 */
    boolean numen$settled();
}
