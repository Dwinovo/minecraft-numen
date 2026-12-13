package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.UUID;

/**
 * 一只同伴此刻的一句近况:面板抬头的第二行、左栏那一行、资料页、轮盘圆心写的都是它,只在这里定。
 *
 * @param key  是哪一种近况:字每帧可以变(后面轮着的点),种类变了才算换了一句
 * @param text 这一帧的字
 */
public record StatusLine(String key, String text) {

    public static StatusLine of(UUID her, long nowMs) {
        var outside = NumenRoster.instance().outside(her);
        if (outside.server()) {
            return new StatusLine("removed", I18n.get(ModLanguageData.Keys.HEADER_REMOVED, outside.reason()));
        }
        if (outside.isOutside()) {
            return new StatusLine("offline", I18n.get(ModLanguageData.Keys.HEADER_OFFLINE));
        }
        // 本能独占着身体:说它在做的那件事,压过循环的近况(她照样能想、能回话,身体在本能手里)
        var held = com.dwinovo.numen.api.client.data.ClientNumenState.hold(her);
        if (held != null) return new StatusLine("held", ActivityWords.text(held.activity()));
        var st = ClientCompanions.get(her).map(CompanionView::status).orElse(null);
        if (st == null) return new StatusLine("online", I18n.get(ModLanguageData.Keys.HEADER_ONLINE));
        if (st.phase() == Phase.COMPACT) {
            return new StatusLine("compacting", I18n.get(ModLanguageData.Keys.HEADER_COMPACTING) + dots(nowMs));
        }
        if (st.phase() == Phase.MODEL) {
            return new StatusLine("typing", I18n.get(ModLanguageData.Keys.HEADER_TYPING) + dots(nowMs));
        }
        if (st.busy()) return new StatusLine("busy", I18n.get(ModLanguageData.Keys.HEADER_BUSY) + dots(nowMs));
        return new StatusLine("online", I18n.get(ModLanguageData.Keys.HEADER_ONLINE));
    }

    /** 她此刻在做事:在想、在干活、在整理记忆,或者身体自己在应对什么。 */
    public boolean active() {
        return key.equals("typing") || key.equals("busy") || key.equals("compacting") || key.equals("held");
    }

    /** "正在输入…"的点:一个、两个、三个轮着来,让"正在"活着。 */
    private static String dots(long nowMs) {
        return ".".repeat(1 + (int) ((nowMs / 350) % 3));
    }
}
