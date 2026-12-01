package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.social.Consent.Side;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.dwinovo.numen.api.social.Fixtures.ALICE;
import static com.dwinovo.numen.api.social.Fixtures.BOB;
import static com.dwinovo.numen.api.social.Fixtures.MAID_A;
import static com.dwinovo.numen.api.social.Fixtures.MAID_B;
import static com.dwinovo.numen.api.social.Fixtures.MAID_C;
import static com.dwinovo.numen.api.social.Fixtures.person;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 边 → 决定者 → 还差谁点头:纯函数,决定者由测试直接给。 */
class ConsentTest {

    private static final Side A = Side.of(MAID_A);
    private static final Side B = Side.of(MAID_B);
    private static final Side C = Side.of(MAID_C);
    private static final Side GROUP = Side.group("g");

    /** alice 是 maidA、maidB 的主人与群主,bob 是 maidC 的主人。 */
    private static final Function<Side, String> DECIDER = side -> Map.of(
            A, ALICE, B, ALICE, C, BOB, GROUP, ALICE, Side.of(person(BOB)), BOB).get(side);

    private static List<Side> remaining(List<Side> sides, Side actedFor, String initiator) {
        return Consent.remaining(sides, Consent.initial(sides, actedFor, initiator, DECIDER));
    }

    @Test
    void theInitiatorsActCoversOnlyTheSideTheyActForAndOnlyIfTheyDecideIt() {
        // 主人的两只互加:替 a 点了头,b 这一边还是他,照样要他点一次
        assertEquals(List.of(B), remaining(List.of(A, B), A, ALICE));
        // 对面是别人的同伴:发起人的举动抵掉自己那一边,对面主人要点头
        assertEquals(List.of(C), remaining(List.of(A, C), A, ALICE));
    }

    @Test
    void anActForASideTheInitiatorDoesNotDecideCoversNothing() {
        Side bob = Side.of(person(BOB));
        // bob 拉人进群,他不是群主:群这一边他抵不掉
        assertEquals(List.of(bob, GROUP), remaining(List.of(bob, GROUP), GROUP, BOB));
        // 群主自己拉:群这一边抵掉
        assertEquals(List.of(bob), remaining(List.of(bob, GROUP), GROUP, ALICE));
    }

    @Test
    void aSideTheActIsNotForIsNeverCovered() {
        // 带同伴进开了审批的群,主人又是群主:替同伴点了头,群这一边仍要他点
        assertEquals(List.of(GROUP), remaining(List.of(A, GROUP), A, ALICE));
    }

    @Test
    void nothingRemainsWhenTheOnlySideIsCovered() {
        assertEquals(List.of(), remaining(List.of(A), A, ALICE));
        // 替之行事的那一边不在(群没开审批)就什么也不抵
        assertEquals(List.of(Side.of(person(BOB))), remaining(List.of(Side.of(person(BOB))), GROUP, ALICE));
    }
}
