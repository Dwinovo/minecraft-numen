package com.dwinovo.numen.api.agent.conversation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 话里的 {@code @名字}:认得准、区间对、补全词和匹配是同一个拼法。 */
class MentionsTest {

    private static final UUID YOU = UUID.randomUUID();     // 小柚
    private static final UUID LAN = UUID.randomUUID();     // 阿岚
    private static final UUID MEI = UUID.randomUUID();     // 小梅

    private static final List<Mentions.Member> CREW = List.of(
            new Mentions.Member(YOU, "小柚"),
            new Mentions.Member(LAN, "阿岚"),
            new Mentions.Member(MEI, "小梅"));

    // ---- 名字怎么认 ----

    /** 名字互为前缀是最容易踩的坑:@Anna 里含着 Ann。 */
    @Test
    void aLongerNameWinsOverItsOwnPrefix() {
        UUID ann = UUID.randomUUID();
        UUID anna = UUID.randomUUID();
        List<Mentions.Member> two = List.of(
                new Mentions.Member(ann, "Ann"),
                new Mentions.Member(anna, "Anna"));

        assertEquals(List.of(anna), Mentions.mentioned("@Anna 过来", two));
        assertEquals(List.of(ann), Mentions.mentioned("@Ann 过来", two));
        assertEquals(List.of(anna, ann), Mentions.mentioned("@Anna 和 @Ann 都来", two));
    }

    @Test
    void anAtInTheMiddleOfASentenceStillCounts() {
        assertEquals(List.of(LAN), Mentions.mentioned("那件事 @阿岚 你怎么看", CREW));
    }

    @Test
    void caseDoesNotMatter() {
        UUID bob = UUID.randomUUID();
        List<Mentions.Member> one = List.of(new Mentions.Member(bob, "Bob"));
        assertEquals(List.of(bob), Mentions.mentioned("@bob come here", one));
    }

    @Test
    void aNameWithoutTheAtIsNotAMention() {
        assertEquals(List.of(), Mentions.mentioned("阿岚今天挖了不少", CREW),
                "说到她不等于喊她");
    }

    // ---- 区间:面板把名字画亮用的就是这一份匹配 ----

    @Test
    void spansCoverExactlyTheMentionedNames() {
        String line = "@小柚 和 @阿岚 一起去";
        List<Mentions.Span> spans = Mentions.spans(line, CREW);
        assertEquals(2, spans.size());
        assertEquals("@小柚", line.substring(spans.get(0).start(), spans.get(0).end()));
        assertEquals(List.of(YOU), spans.get(0).whom());
        assertEquals("@阿岚", line.substring(spans.get(1).start(), spans.get(1).end()));
        assertEquals(List.of(LAN), spans.get(1).whom());
    }

    @Test
    void spansComeInOrderOfAppearance() {
        List<Mentions.Span> spans = Mentions.spans("@阿岚 先,@小柚 后", CREW);
        assertTrue(spans.get(0).start() < spans.get(1).start());
        assertEquals(List.of(LAN), spans.get(0).whom());
        assertEquals(List.of(YOU), spans.get(1).whom());
    }

    @Test
    void anUnknownNameMentionsNobody() {
        assertEquals(List.of(), Mentions.mentioned("@谁啊 在吗", CREW));
    }

    @Test
    void sayingTheSameNameTwiceStillWakesHerOnce() {
        assertEquals(List.of(YOU), Mentions.mentioned("@小柚 你听见没 @小柚", CREW));
    }

    /**
     * 两只同伴重名时,喊那个名字就是把她们都喊上。
     *
     * <p>名字不是唯一的(召唤时不拦重名),而"按成员顺序挑第一只"挑中谁完全取决于建群时
     * 勾选的先后——主人看不见那个顺序,也就无从预料谁会应声。宁可两只都来。
     */
    @Test
    void twoCompanionsSharingANameBothWakeUp() {
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        List<Mentions.Member> twins = List.of(
                new Mentions.Member(one, "小柚"),
                new Mentions.Member(two, "小柚"));
        assertEquals(List.of(one, two), Mentions.mentioned("@小柚 过来", twins));
    }

    /** 补全词只从名单来,而且正是匹配认的那个拼法:补出来的 @名字,话里一写就喊得到。 */
    @Test
    void completionWordsAreTheMembersNamesAndEachOneCallsHerBack() {
        assertEquals(List.of("@小柚", "@阿岚", "@小梅"), Mentions.words(CREW));
        for (Mentions.Member member : CREW) {
            assertEquals(List.of(member.uuid()), Mentions.mentioned(Mentions.word(member.name()), CREW));
        }
    }

    @Test
    void twoCompanionsSharingANameGiveOneCompletionWord() {
        List<Mentions.Member> twins = List.of(
                new Mentions.Member(UUID.randomUUID(), "小柚"),
                new Mentions.Member(UUID.randomUUID(), "小柚"));
        assertEquals(List.of("@小柚"), Mentions.words(twins));
    }
}
