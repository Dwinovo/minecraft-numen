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
        return laid.computeIfAbsent(new LayKey(doc, width), k -> RichLayout.layout(k.doc(), k.width(), RichText.metrics(s)));
    }

    /** 一段原样的字(整段同一种样式)按宽折行,保留它自己的换行(空行也占一行)。 */
    RichLayout.Laid wrap(IDrawSurface s, String text, int style, int width) {
        Doc doc = plains.computeIfAbsent(new PlainKey(text, style), k -> {
            List<Doc.Block> out = new ArrayList<>();
            for (String line : k.text().split("\\R", -1)) {
                out.add(Doc.Para.of(List.of(new Doc.Run(line, k.style(), null))));
            }
            return new Doc(out);
        });
        return lay(s, doc, Math.max(1, width));
    }

    void clear() {
        laid.clear();
        plains.clear();
    }
}
