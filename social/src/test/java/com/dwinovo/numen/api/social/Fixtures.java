package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.TestDb;

import java.util.Map;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 各测试共用的几个人、几只同伴与一份名册:alice 有 maidA、maidB,bob 有 maidC,carol 没有同伴。 */
final class Fixtures {

    static final long NOW = 1000;

    static final String ALICE = "alice";
    static final String BOB = "bob";
    static final String CAROL = "carol";

    static final Party MAID_A = Party.companion("maidA");
    static final Party MAID_B = Party.companion("maidB");
    static final Party MAID_C = Party.companion("maidC");

    /** 名册:同伴 → 主人。不在里面的同伴不存在。 */
    static final Directory DIRECTORY = companion -> {
        String owner = Map.of("maidA", ALICE, "maidB", ALICE, "maidC", BOB).get(companion);
        if (owner == null) {
            throw new Refusal(Reason.UNKNOWN_COMPANION, "no companion '" + companion + "'");
        }
        return owner;
    };

    private Fixtures() {
    }

    static Party person(String id) {
        return Party.person(id);
    }

    /** 车道上的失败包在 ExecutionException 里;原因链里要有 {@link Refusal},且原因代码对得上。 */
    static void assertRefused(Reason expected, TestDb.ThrowingRunnable action) {
        Throwable cause = assertThrows(ExecutionException.class, action::run);
        while (cause != null && !(cause instanceof Refusal)) {
            cause = cause.getCause();
        }
        assertNotNull(cause, "expected a Refusal in the cause chain");
        assertEquals(expected, ((Refusal) cause).reason());
    }

    /** 建一个群:{@code owner} 建,{@code others} 依次进群(直接落地,不走申请)。 */
    static void group(TestDb db, String id, String owner, Party... others) throws Exception {
        db.run(tx -> {
            Groups.create(tx, id, "group " + id, owner, NOW);
            for (Party other : others) {
                Groups.admit(tx, DIRECTORY, id, other, NOW);
            }
        });
    }
}
