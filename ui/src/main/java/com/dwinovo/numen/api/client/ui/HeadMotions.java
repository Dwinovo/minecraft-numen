package com.dwinovo.numen.api.client.ui;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 每颗头的动作状态都住在这里,按"哪一处的哪一位她"取:界面重建、列表刷新、换页,同一颗头的动作都接着走,不重新开始。
 * 键由调用方定,同一位她出现在几处就用几个键(每处各走各的)。每帧每颗头只推进一次。
 */
public final class HeadMotions {

    /** 一次推进最多补这么久:再长是卡住了或隔了很久才又画到这颗头,不补。 */
    private static final float MAX_DT = 0.25f;
    /** 这么久没人取就当它不在屏幕上了,丢掉。 */
    private static final long STALE_MS = 5000;

    private static final class Entry {
        final HeadMotion motion;
        long lastMs;

        Entry(HeadMotion motion, long nowMs) {
            this.motion = motion;
            this.lastMs = nowMs;
        }
    }

    private final Map<Object, Entry> heads = new HashMap<>();
    private long sweptMs;

    /** 取这颗头此刻的动作(并按距上次取的时间推进一帧)。第一次取时从 {@code busy} 的样子开始。 */
    public HeadMotion step(Object key, boolean busy, HeadMotion.Look look, long nowMs, boolean reduced) {
        sweep(nowMs);
        Entry e = heads.get(key);
        if (e == null) {
            e = new Entry(new HeadMotion(busy, (key.hashCode() & 0xFF) / 255f * 9f), nowMs);
            heads.put(key, e);
        }
        float dt = Math.min(MAX_DT, Math.max(0f, (nowMs - e.lastMs) / 1000f));
        e.lastMs = nowMs;
        e.motion.update(busy, look, nowMs, dt, reduced);
        return e.motion;
    }

    private void sweep(long nowMs) {
        if (nowMs - sweptMs < STALE_MS) return;
        sweptMs = nowMs;
        for (Iterator<Entry> it = heads.values().iterator(); it.hasNext(); ) {
            if (nowMs - it.next().lastMs > STALE_MS) it.remove();
        }
    }
}
