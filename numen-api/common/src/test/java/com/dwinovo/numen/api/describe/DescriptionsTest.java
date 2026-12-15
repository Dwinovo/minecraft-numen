package com.dwinovo.numen.api.describe;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.sdk.Countdown;
import com.dwinovo.numen.api.sdk.LuaCodecs;
import com.dwinovo.numen.api.sdk.Doc;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 问一圈"这是什么":登记着的回答者挨个问,认得的各说几个字段、摊成同一张表、按登记先后;不认得的不占字段,出错的只丢它自己那一条。
 * 一个字段只有一个主人:被出题的一方占着的、别的回答者已经声明的字段,登记当场失败;名字在脚本里写不出来、或和已有的重名,也是。
 */
class DescriptionsTest {

    private static final BlockPos AT = BlockPos.ZERO;
    private static final com.dwinovo.numen.api.sdk.Codec<?> STRING = LuaCodecs.of(String.class, "gt");
    private static final com.dwinovo.numen.api.sdk.Codec<?> BOOLEAN = LuaCodecs.of(Boolean.class, "gt");
    private static final com.dwinovo.numen.api.sdk.Codec<?> INTEGER = LuaCodecs.of(Integer.class, "gt");

    private static final Describer<BlockPos> STORAGE = Describer.<BlockPos>builder()
            .field("gt_items", STRING, "What it holds.")
            .read((her, pos) -> Map.of("gt_items", "raw_iron"));
    private static final Describer<BlockPos> STRANGER = Describer.<BlockPos>builder()
            .field("gt_stranger", STRING, "Never said.")
            .read((her, pos) -> null);
    private static final Describer<BlockPos> SMELTER = Describer.<BlockPos>builder()
            .field("gt_running", BOOLEAN, "Whether it runs.")
            .field("gt_progress", INTEGER, "How far along.")
            .read((her, pos) -> {
                Map<String, Object> said = new LinkedHashMap<>();
                said.put("gt_running", true);
                said.put("gt_progress", 8);
                return said;
            });

    record Fuel(@Doc("Burn ticks left.") int gtFuel, @Doc("What burns.") Optional<String> gtWhat) {}

    /** 按先后登记几个回答者跑一段,不论成败都撤掉:这张表是全进程共用的。 */
    private static void with(LinkedHashMap<String, Describer<BlockPos>> describers, Runnable body) {
        List<Handle> handles = new ArrayList<>();
        try {
            describers.forEach((name, describer) -> handles.add(Questions.BLOCK.register(name, describer)));
            body.run();
        } finally {
            handles.forEach(Handle::close);
        }
    }

    @Test
    void everyoneWhoKnowsFillsOneFlatTableInRegistrationOrder() {
        LinkedHashMap<String, Describer<BlockPos>> describers = new LinkedHashMap<>();
        describers.put("gt_storage", STORAGE);
        describers.put("gt_stranger", STRANGER);
        describers.put("gt_smelter", SMELTER);
        with(describers, () -> {
            Map<String, Object> said = Descriptions.of(Questions.BLOCK, null, AT);
            // 回答当场写成脚本的普通值:整数读回是 Long;字段没有回答者的名字那一层
            assertEquals(Map.of("gt_items", "raw_iron", "gt_running", true, "gt_progress", 8L), said);
            assertEquals(List.of("gt_items", "gt_running", "gt_progress"), List.copyOf(said.keySet()));
        });
    }

    @Test
    void answerersWithNothingToSayAddNothing() {
        LinkedHashMap<String, Describer<BlockPos>> describers = new LinkedHashMap<>();
        describers.put("gt_silent", STRANGER);
        describers.put("gt_empty", Describer.<BlockPos>builder().field("gt_empty", STRING, "-")
                .read((her, pos) -> Map.of()));
        with(describers, () -> assertEquals(Map.of(), Descriptions.of(Questions.BLOCK, null, AT)));
    }

    @Test
    void anAnswererThatThrowsLosesOnlyItsOwnFields() {
        LinkedHashMap<String, Describer<BlockPos>> describers = new LinkedHashMap<>();
        describers.put("gt_broken", Describer.<BlockPos>builder().field("gt_broken", STRING, "-").read((her, pos) -> {
            throw new IllegalStateException("broken");
        }));
        describers.put("gt_overreach", Describer.<BlockPos>builder().field("gt_mine", STRING, "-")
                .read((her, pos) -> Map.of("gt_mine", "ok", "gt_not_mine", "no")));
        describers.put("gt_sound", Describer.<BlockPos>builder().field("gt_note", STRING, "-")
                .read((her, pos) -> Map.of("gt_note", "still here")));
        with(describers, () -> assertEquals(Map.of("gt_note", "still here"),
                Descriptions.of(Questions.BLOCK, null, AT)));
    }

    @Test
    void aRecordDeclaresItsComponentsAndAnOptionalOneMayBeAbsent() {
        Describer<BlockPos> fuel = Describer.of("gt", Fuel.class, (her, pos) -> new Fuel(40, Optional.empty()));
        assertEquals(List.of("gt_fuel", "gt_what"), fuel.fields().stream().map(Describer.Field::name).toList());
        assertEquals("Burn ticks left.", fuel.fields().get(0).doc());
        assertEquals(Map.of("gt_fuel", 40L), Describer.of("gt", Fuel.class,
                (her, pos) -> new Fuel(40, Optional.empty())).describe(null, AT));
        assertEquals(Map.of(), Describer.<BlockPos, Fuel>of("gt", Fuel.class, (her, pos) -> null).describe(null, AT));
        LinkedHashMap<String, Describer<BlockPos>> describers = new LinkedHashMap<>();
        describers.put("gt_fuel", fuel);
        with(describers, () -> assertEquals(List.of("gt_fuel", "gt_what"),
                Descriptions.declared(Questions.BLOCK).stream().map(Describer.Field::name).toList()));
    }

    @Test
    void onlyTheAnswerersMarkedEveryTurnAreAskedForTheTurn() {
        Describer<BlockPos> plain = Describer.<BlockPos>builder().field("gt_a", INTEGER, "-").read((her, pos) -> null);
        assertEquals(false, plain.isEveryTurn());
        assertEquals(true, plain.everyTurn().isEveryTurn());
        LinkedHashMap<String, Describer<BlockPos>> describers = new LinkedHashMap<>();
        describers.put("gt_storage", STORAGE);
        describers.put("gt_smelter", SMELTER.everyTurn());
        with(describers, () -> {
            assertEquals(Map.of("gt_running", true, "gt_progress", 8L),
                    Descriptions.everyTurn(Questions.BLOCK, null, AT));
            assertEquals(3, Descriptions.of(Questions.BLOCK, null, AT).size(), "全问一遍时每个回答者都问");
        });
    }

    /** 倒计时的字段:回答者交剩下的刻数,结果里是整秒(往上取整,过了头是 0);record 套着的每一层、列表里的每一项都一样。 */
    record Burn(@Countdown @Doc("Seconds left.") int gtSecondsLeft) {}

    record Burning(@Doc("What burns.") List<Burn> gtBurns, @Countdown @Doc("Seconds to go.") Optional<Integer> gtSecondsToGo) {}

    @Test
    void aCountdownIsGivenInTicksAndWrittenInWholeSecondsAtEveryDepth() {
        Describer<BlockPos> burning = Describer.of("gt", Burning.class,
                (her, pos) -> new Burning(List.of(new Burn(41), new Burn(1), new Burn(-5)), Optional.of(200)));
        assertEquals(Map.of("gt_burns", List.of(Map.of("gt_seconds_left", 3L), Map.of("gt_seconds_left", 1L),
                Map.of("gt_seconds_left", 0L)), "gt_seconds_to_go", 10L), burning.describe(null, AT));

        Describer<BlockPos> built = Describer.<BlockPos>builder().countdownField("gt_seconds_left", INTEGER, "-")
                .field("gt_other", INTEGER, "-").read((her, pos) -> Map.of("gt_seconds_left", 41, "gt_other", 41));
        assertEquals(Map.of("gt_seconds_left", 3L, "gt_other", 41L), built.describe(null, AT));
    }

    @Test
    void aFieldWithAnOwnerAlreadyIsRefusedAtRegistration() {
        Handle first = Questions.BLOCK.register("gt_first", SMELTER);
        try {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> Questions.BLOCK
                    .register("gt_second", Describer.<BlockPos>builder().field("gt_progress", INTEGER, "-")
                            .read((her, pos) -> null)));
            assertTrue(refused.getMessage().contains("gt_progress") && refused.getMessage().contains("gt_first"),
                    refused.getMessage());
        } finally {
            first.close();
        }
    }

    @Test
    void aNameTheQuestionKeepsForIdentityCannotBeDeclared() {
        for (String reserved : new String[] {"name", "pos", "distance"}) {
            assertThrows(IllegalArgumentException.class, () -> Questions.BLOCK.register("gt_taker",
                    Describer.<BlockPos>builder().field(reserved, STRING, "-").read((her, pos) -> null)),
                    "'" + reserved + "' was declared as a field of a block answer");
        }
    }

    @Test
    void aSecondAnswererUnderTheSameNameIsRefusedAtRegistration() {
        Handle first = Questions.BLOCK.register("gt_twice", STRANGER);
        try {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> Questions.BLOCK.register("gt_twice", SMELTER));
            assertTrue(refused.getMessage().contains("gt_twice"), refused.getMessage());
        } finally {
            first.close();
        }
    }

    @Test
    void aNameAScriptCannotWriteIsRefusedAtRegistration() {
        for (String name : new String[] {"", "Smelter", "my-smelter", "my smelter", "9lives", "end"}) {
            assertThrows(IllegalArgumentException.class, () -> Questions.BLOCK.register(name, STRANGER),
                    "'" + name + "' was taken as an answerer's name");
        }
        assertThrows(IllegalArgumentException.class, () -> Questions.BLOCK.register(null, STRANGER));
    }
}
