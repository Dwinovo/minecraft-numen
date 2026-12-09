package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.contact.Reply;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 三个联系人工具:参数怎么读、说明与性质、服务端写好的答复原样转交,被拒绝是一次失败的调用。 */
class ContactToolsTest {

    /** 记下工具问了服务端什么,答复由用例给。 */
    private static final class Seat implements ToolAnchor {
        final List<String> asked = new ArrayList<>();
        Reply answer = new Reply("answer", false, 0);

        @Override
        public UUID entityUuid() {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.dwinovo.numen.api.agent.memory.NoteBook notes() {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.dwinovo.numen.api.agent.skill.SkillRegistry skills() {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletableFuture<String> searchApi(String query, int maxResults) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletableFuture<Reply> listContacts() {
            asked.add("list");
            return CompletableFuture.completedFuture(answer);
        }

        @Override
        public CompletableFuture<Reply> readMessages(String contact, Long before, int limit) {
            asked.add("read " + contact + " " + before + " " + limit);
            return CompletableFuture.completedFuture(answer);
        }

        @Override
        public CompletableFuture<Reply> sendMessage(String to, String message, boolean everyone) {
            asked.add("send " + to + " " + message + " " + everyone);
            return CompletableFuture.completedFuture(answer);
        }

        @Override
        public CompletableFuture<com.dwinovo.numen.api.scene.SceneReply> scene(com.dwinovo.numen.api.scene.SceneRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletableFuture<com.dwinovo.numen.api.agent.llm.KeptPicture> keepPicture(
                com.dwinovo.numen.api.agent.provider.Picture picture) {
            throw new UnsupportedOperationException();
        }

        @Override
        public QuestionDesk questions() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean channelVisit() {
            return false;
        }
    }

    private final Seat seat = new Seat();

    private String run(NumenTool tool, String args) {
        AtomicReference<String> result = new AtomicReference<>();
        tool.invoke(new ToolCall("c1", tool.name(), args, seat, result::set));
        return result.get();
    }

    @Test
    void listingAsksTheServerAndPassesItsWordsThrough() {
        seat.answer = new Reply("player@c4c4c4: companion \"Momo\", 0 unread", false, 0);

        String result = run(new ContactTools.ListContacts(), "{}");

        assertEquals(List.of("list"), seat.asked);
        assertEquals("player@c4c4c4: companion \"Momo\", 0 unread", ToolOutcome.modelText(result));
        assertFalse(ToolOutcome.failed(result));
    }

    @Test
    void readingDefaultsToTheUnreadOnesAndTheDefaultLimitAndAskedLimitsAreChecked() {
        run(new ContactTools.ReadMessages(), "{\"contact\":\"group@abcdef\"}");
        run(new ContactTools.ReadMessages(), "{\"contact\":\"group@abcdef\",\"before\":12,\"limit\":5}");
        String tooMany = run(new ContactTools.ReadMessages(), "{\"contact\":\"group@abcdef\",\"limit\":51}");
        String missing = run(new ContactTools.ReadMessages(), "{}");

        assertEquals(List.of("read group@abcdef null 24", "read group@abcdef 12 5"), seat.asked);
        assertTrue(ToolOutcome.failed(tooMany));
        assertEquals("'limit' is between 1 and 50; got 51", ToolOutcome.modelText(tooMany));
        assertEquals("argument 'contact' is missing", ToolOutcome.modelText(missing));
    }

    @Test
    void sendingNeedsWhoAndWhatAndTheEveryoneFlagIsOptional() {
        run(new ContactTools.SendMessage(), "{\"to\":\"group@abcdef\",\"message\":\"hello\"}");
        run(new ContactTools.SendMessage(), "{\"to\":\"group@abcdef\",\"message\":\"hello\",\"everyone\":true}");
        String noText = run(new ContactTools.SendMessage(), "{\"to\":\"group@abcdef\"}");

        assertEquals(List.of("send group@abcdef hello false", "send group@abcdef hello true"), seat.asked);
        assertEquals("argument 'message' is missing", ToolOutcome.modelText(noText));
    }

    @Test
    void aRefusalIsAFailedCallCarryingTheSentenceTheServerWrote() {
        seat.answer = new Reply("\"x\" is not one of your contacts. ListContacts shows them.", true, 0);

        String result = run(new ContactTools.SendMessage(), "{\"to\":\"x\",\"message\":\"hi\"}");

        assertTrue(ToolOutcome.failed(result));
        assertEquals("\"x\" is not one of your contacts. ListContacts shows them.", ToolOutcome.modelText(result));
    }

    @Test
    void theDescriptionsAndHintsAreTheOnesTheDesignWrote() {
        assertEquals("Lists your contacts: the people, companions and groups you can exchange messages with, and how many "
                + "unread messages each has. Your owner is not a contact: what you say directly already reaches your owner. "
                + "Only your owner adds contacts and puts you in groups.", new ContactTools.ListContacts().description());
        assertEquals("Sends one message to a contact or a group: the only way your words reach anyone but your owner. "
                + "In a group, @Name addresses a member. Say it once and in full.", new ContactTools.SendMessage().description());
        assertEquals("Reads messages of one contact or group. Without \"before\" it returns what you have not read yet and "
                + "marks it read. Messages that woke you were already shown to you; use this for a chat that ListContacts or "
                + "the unread note says has more.", new ContactTools.ReadMessages().description());
        assertTrue(new ContactTools.ListContacts().hints().readOnly());
        assertFalse(new ContactTools.SendMessage().hints().idempotent());
        assertFalse(new ContactTools.SendMessage().hints().readOnly());
    }
}
