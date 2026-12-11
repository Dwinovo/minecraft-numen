package com.dwinovo.numen.api.client.ui.widget;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ButtonTest {

    @Test
    void aGhostButtonHasNoFillUntilHovered() {
        UiRoot root = new UiRoot();
        Button b = root.add(new Button("检测", Button.Style.GHOST, () -> { }));
        b.setBounds(0, 0, 60, 16);
        WidgetTestSupport.FakeSurface s = new WidgetTestSupport.FakeSurface();
        b.render(s, WidgetTestSupport.C, -100, -100, 0);
        assertEquals(0, s.rounds.get(0)[4] >>> 24, "幽灵钮:不悬停时底是全透明的");
        assertTrue(s.texts.contains("检测"));
    }

    @Test
    void aPrimaryButtonIsFilledWithTheAccent() {
        UiRoot root = new UiRoot();
        Button b = root.add(new Button("保存", Button.Style.ACCENT, () -> { }));
        b.setBounds(0, 0, 60, 18);
        WidgetTestSupport.FakeSurface s = new WidgetTestSupport.FakeSurface();
        b.render(s, WidgetTestSupport.C, -100, -100, 0);
        assertEquals(WidgetTestSupport.C.accent(), s.rounds.get(0)[4], "主按钮的底是强调色");
    }

    @Test
    void aGhostButtonWithAnIconDrawsTheIconNotItsLabel() {
        UiRoot root = new UiRoot();
        Button b = root.add(new Button("复制", Button.Style.GHOST, () -> { }).icon(12, "copy"));
        b.setBounds(10, 20, 14, 14);
        WidgetTestSupport.FakeSurface s = new WidgetTestSupport.FakeSurface();
        b.render(s, WidgetTestSupport.C, -100, -100, 0);
        assertEquals(1, s.icons.size(), "设了图标的幽灵钮要画图标");
        Object[] drawn = s.icons.get(0);
        assertEquals("copy", drawn[0]);
        assertEquals(11f, drawn[1], "图标在钮里水平居中");
        assertEquals(21f, drawn[2], "图标在钮里垂直居中");
        assertEquals(12, drawn[3]);
        assertTrue(s.texts.isEmpty(), "图标钮不画 label,label 只留给悬停提示");
    }
}
