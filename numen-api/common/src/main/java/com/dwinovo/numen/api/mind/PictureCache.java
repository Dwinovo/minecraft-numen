package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.llm.Pictures;
import com.dwinovo.numen.api.agent.provider.Picture;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一只大脑手边的图:内存里按编号存,发请求前 {@link Pictures#get} 按编号取。同一个编号永远是同一份字节,所以先放进来的算数;
 * 整理对话后不再在上下文里的图留着不管,进程结束就没了。
 */
public final class PictureCache implements Pictures {

    private final Map<String, Picture> byId = new ConcurrentHashMap<>();

    /** 放进一张图;这个编号已经有就保留原来的那份。 */
    public void put(String id, Picture picture) {
        byId.putIfAbsent(id, picture);
    }

    @Override
    public Picture get(String id) {
        return byId.get(id);
    }
}
