package com.dwinovo.numen.api.sdk;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 实体身份:短码从 UUID 前六位来,写成什么样才读得回,找到几只怎么说。 */
class EntityLabelTest {

    @Test
    void theCodeIsTheFirstSixHexDigitsOfTheUuid() {
        assertEquals("3f9a1c", EntityLabel.code(UUID.fromString("3f9a1c07-4b2e-4d11-9a55-0123456789ab")));
    }

    @Test
    void aMobIsKindAtSixHexDigitsAndAPlayerIsAName() {
        assertTrue(EntityLabel.valid("zombie@3f9a1c"));
        assertTrue(EntityLabel.valid("touhou_little_maid.maid@0a1b2c"));
        assertTrue(EntityLabel.valid("player@ab12cd"), "玩家和别的实体同一种格式");
        assertFalse(EntityLabel.valid("Steve"), "名字不是身份");
        assertFalse(EntityLabel.valid("home"));
        assertFalse(EntityLabel.valid("zombie@3f9a1"), "短码是六位");
        assertFalse(EntityLabel.valid("zombie@3F9A1C"), "短码是小写十六进制");
        assertFalse(EntityLabel.valid("zombie@3f9a1g"));
                assertFalse(EntityLabel.valid(""));
    }

    @Test
    void whereAPersonReadsIdentitiesBecomeTheNamesTheReaderKnows() {
        java.util.function.UnaryOperator<String> known = id -> switch (id) {
            case "player@36532b" -> "Alex";
            case "group@dfcac3" -> "Barn crew";
            default -> null;
        };

        assertEquals("Alex: 42", EntityLabel.named("player@36532b: 42", known));
        assertEquals("Sent to Alex.", EntityLabel.named("Sent to player@36532b (Alex).", known), "跟着的名字一并换掉");
        assertEquals("Barn crew", EntityLabel.named("group@dfcac3", known));
        assertEquals("Follow Alex past zombie", EntityLabel.named("Follow player@36532b past zombie@3f9a1c", known),
                "读的人不认得、文字里也没带名字的,只留种类");
        assertEquals("Buddy bit touhou_little_maid.maid", EntityLabel.named(
                "wolf@0b0b0b (Buddy) bit touhou_little_maid.maid@0a1b2c", known), "读的人不认得的,用文字里带着的名字");
        assertEquals("Mine the iron", EntityLabel.named("Mine the iron", known));
    }

    @Test
    void aShownPlayerReadsBackAsItsCodeAndName() {
        UUID steve = UUID.fromString("3f9a1c07-4b2e-4d11-9a55-0123456789ab");

        EntityLabel.ShownPlayer named = EntityLabel.readShown(EntityLabel.shown(steve, "Steve (the) Miner"));
        assertEquals("player@3f9a1c", named.id());
        assertEquals("3f9a1c", named.code());
        assertEquals("Steve (the) Miner", named.name(), "名字里有括号也整个读回来");

        EntityLabel.ShownPlayer bare = EntityLabel.readShown(EntityLabel.shown(steve, null));
        assertEquals("3f9a1c", bare.code());
        assertEquals("", bare.name(), "名字查不到时只写了身份");

        assertEquals(null, EntityLabel.readShown("zombie@3f9a1c"), "不是玩家");
        assertEquals(null, EntityLabel.readShown("Steve"), "名字不是身份");
        assertEquals(null, EntityLabel.readShown(null));
    }

    @Test
    void zeroHitsNoneOneHitFoundSeveralClash() {
        assertInstanceOf(EntityLabel.Match.None.class, EntityLabel.classify(List.of()));
        assertEquals("a", ((EntityLabel.Match.Found<String>) EntityLabel.classify(List.of("a"))).entity());
        var clash = assertInstanceOf(EntityLabel.Match.Ambiguous.class, EntityLabel.classify(List.of("a", "b")));
        assertEquals(List.of("a", "b"), clash.candidates());
    }
}
