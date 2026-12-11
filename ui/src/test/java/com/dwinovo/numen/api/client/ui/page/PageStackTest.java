package com.dwinovo.numen.api.client.ui.page;

import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 页栈只管顺序与过渡:谁在栈顶、事件给谁、退一步退的是什么、过渡走完之后只画栈顶。 */
class PageStackTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);

    /** 记下自己被叫了什么的假页;{@code inner} = 页里还有几步可退。 */
    private static final class FakePage implements Page {
        final String name;
        final List<String> log;
        int inner;

        FakePage(String name, List<String> log) {
            this.name = name;
            this.log = log;
        }

        @Override public void render(Frame f, int x, int y, int w, int h) {
            log.add("render " + name);
        }

        @Override public boolean keyPressed(int keyCode, int modifiers) {
            log.add("key " + name);
            return true;
        }

        @Override public boolean back() {
            if (inner > 0) {
                inner--;
                return true;
            }
            return false;
        }

        @Override public void shown() {
            log.add("shown " + name);
        }

        @Override public void hidden() {
            log.add("hidden " + name);
        }
    }

    private final List<String> log = new ArrayList<>();
    private final PageStack stack = new PageStack();
    private final Frame frame = new Frame(ms -> ms);

    private void draw(long now) {
        frame.begin(new RecordingSurface(), PAL, now);
        stack.render(frame, 0, 0, 200, 100);
    }

    @Test
    void eventsGoToTheTopPageOnly() {
        stack.reset(new FakePage("list", log));
        stack.push(new FakePage("form", log));
        log.clear();
        assertTrue(stack.keyPressed(65, 0));
        assertEquals(List.of("key form"), log);
    }

    @Test
    void pushingHidesThePageUnderneathAndPoppingShowsItAgain() {
        FakePage list = new FakePage("list", log);
        stack.reset(list);
        stack.push(new FakePage("form", log));
        assertTrue(stack.pop());
        assertEquals(List.of("shown list", "hidden list", "shown form", "hidden form", "shown list"), log);
        assertSame(list, stack.top());
    }

    @Test
    void backFirstLetsThePageStepBackThenPopsItAndStopsAtTheRoot() {
        stack.reset(new FakePage("list", log));
        FakePage form = new FakePage("form", log);
        form.inner = 1;
        stack.push(form);
        assertTrue(stack.back(), "页里还有一步可退:退的是页里那一步");
        assertEquals(2, stack.depth());
        assertTrue(stack.back(), "页里退完了:弹出这一页");
        assertEquals(1, stack.depth());
        assertFalse(stack.back(), "已经在栈底:页栈不替宿主决定关不关");
    }

    @Test
    void bothPagesAreDrawnDuringTheTransitionAndOnlyTheTopAfterIt() {
        stack.reset(new FakePage("list", log));
        stack.push(new FakePage("form", log));
        log.clear();
        draw(0);
        draw(100);
        assertEquals(List.of("render list", "render form", "render list", "render form"), log);
        log.clear();
        draw(10_000);
        assertEquals(List.of("render form"), log);
    }

    @Test
    void swappingTheRootDropsEverythingAboveIt() {
        stack.reset(new FakePage("skills", log));
        stack.push(new FakePage("detail", log));
        FakePage persona = new FakePage("persona", log);
        stack.swapRoot(persona);
        assertEquals(1, stack.depth());
        assertSame(persona, stack.top());
        assertFalse(stack.pop());
    }
}
