package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.part.Composer;
import net.minecraft.client.resources.language.NumenTestLanguage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 输入行上:斜杠开头的是命令、交给命令层,不当话发出去;别的话照常发出去。 */
class ChatInputBarCommandTest {

    private static final UUID HER = UUID.fromString("33333333-3333-3333-3333-333333333333");

    /** 回主人的话按语言键写,单测里装上英文才读得到它说了什么。 */
    @BeforeAll
    static void english() {
        NumenTestLanguage.install();
    }

    /** 记下输入行交给宿主的两样东西:说出去的话、命令的回话。 */
    private static final class Host implements ChatInputBar.Host {
        final CompanionView loop;
        final List<String> sent = new ArrayList<>();
        final List<String> replies = new ArrayList<>();

        Host(CompanionView loop) {
            this.loop = loop;
        }

        @Override public boolean onSend(String text) { sent.add(text); return true; }
        @Override public void onAbort() { }
        @Override public boolean canAbort() { return false; }
        @Override public String hint() { return ""; }
        @Override public CompanionView loop() { return loop; }
        @Override public void onCommandReply(String reply) { replies.add(reply); }
    }

    private static ChatInputBar bar(Host host) {
        ChatInputBar bar = new ChatInputBar(host, EnumSet.of(ChatInputBar.Key.SEND), Composer.FIELD);
        bar.build(0, 0, 200, 20);
        return bar;
    }

    private static void type(ChatInputBar bar, String text) {
        bar.setText(text);
        bar.keyPressed(KeyCodes.ENTER, 0);
    }

    @Test
    void plainWordsStillGoOut() {
        Host host = new Host(new CompanionView(HER, null, feed -> { }));
        type(bar(host), "大家好");
        assertEquals(List.of("大家好"), host.sent);
        assertTrue(host.replies.isEmpty(), host.replies.toString());
    }

    @Test
    void facingOneCompanionTheCommandLayerAnswersAsBefore() {
        Host host = new Host(new CompanionView(HER, null, feed -> { }));
        type(bar(host), "/nosuchthing");
        assertTrue(host.sent.isEmpty(), host.sent.toString());
        assertEquals(1, host.replies.size());
        String reply = host.replies.get(0);
        assertNotNull(reply);
        assertTrue(reply.contains("/nosuchthing"), reply);
    }
}
