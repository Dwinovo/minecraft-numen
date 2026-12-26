package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话流的排版缓存:同一份富文本、同一宽度只排一次;同一段原样的字只建一次 {@link Doc}。块每帧重排是为了活着的东西
 * (转圈、在飞的字)不用另设失效,而断行是这一路里最贵的一步——历史消息每帧重排一遍,话一长整个界面就卡。访问序 LRU。
 */
final class TextCache {

    private record LayKey(Doc doc, int width) {}

    private record PlainKey(String text, int style) {}

    private final Map<LayKey, RichLayout.Laid> laid = lru();
    private final Map<PlainKey, Doc> plains = lru();
    private long layoutCount;
    private long hitCount;

    private static <K, V> Map<K, V> lru() {
        return new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > 1024;
            }
        };
    }

    /** 一份富文本按宽折行。 */
    RichLayout.Laid lay(IDrawSurface s, Doc doc, int width) {
        LayKey key = new LayKey(doc, width);
        RichLayout.Laid hit = laid.get(key);
        if (hit != null) {
            hitCount++;
            return hit;
        }
        layoutCount++;
        RichLayout.Laid built = RichLayout.layout(doc, width, RichText.metrics(s));
        laid.put(key, built);
        return built;
    }

    /** 仅测高用的富文本折行:优先复用已有缓存,未命中时不写入 LRU,避免冷块冲刷热视口。 */
    RichLayout.Laid measureLay(IDrawSurface s, Doc doc, int width) {
        LayKey key = new LayKey(doc, width);
        RichLayout.Laid hit = laid.get(key);
        if (hit != null) {
            hitCount++;
            return hit;
        }
        layoutCount++;
        return RichLayout.layout(doc, width, RichText.metrics(s));
    }

    /** 将本帧测高阶段刚生成的排版结果放入缓存,避免同一帧内视口二次断行。 */
    void putLaid(Doc doc, int width, RichLayout.Laid value) {
        laid.put(new LayKey(doc, width), value);
    }

    /** 一段原样的字(整段同一种样式)按宽折行,保留它自己的换行(空行也占一行)。 */
    RichLayout.Laid wrap(IDrawSurface s, String text, int style, int width) {
        Doc doc = plains.computeIfAbsent(new PlainKey(text, style), k -> plainDoc(k.text(), k.style()));
        return lay(s, doc, Math.max(1, width));
    }

    /** 仅测高用的纯文本折行:不读写 plains 与 laid LRU,避免冷块冲刷热视口。 */
    RichLayout.Laid measureWrap(IDrawSurface s, String text, int style, int width) {
        layoutCount++;
        return RichLayout.layout(plainDoc(text, style), Math.max(1, width), RichText.metrics(s));
    }

    private static Doc plainDoc(String text, int style) {
        List<Doc.Block> out = new ArrayList<>();
        for (String line : text.split("\\R", -1)) {
            out.add(Doc.Para.of(List.of(new Doc.Run(line, style, null))));
        }
        return new Doc(out);
    }

    long layoutCount() {
        return layoutCount;
    }

    long hitCount() {
        return hitCount;
    }

    void resetCounters() {
        layoutCount = 0;
        hitCount = 0;
    }

    int laidSize() {
        return laid.size();
    }

    int plainsSize() {
        return plains.size();
    }

    void clear() {
        laid.clear();
        plains.clear();
    }
}
