package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.script.ApiError;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 按名字找物品的排法:整个名字、开头、含有、id,依次靠前,大小写不计,条数封顶。 */
class ItemNamesTest {

    private static ItemNames.Match m(String item, String name) {
        return new ItemNames.Match(item, name);
    }

    private static List<String> ids(ItemNames.Matches found) {
        return found.items().stream().map(ItemNames.Match::item).toList();
    }

    @Test
    void theWholeNameComesBeforeNamesThatStartWithIt() {
        ItemNames.Matches found = ItemNames.find("铁锭", Stream.of(
                m("minecraft:iron_block", "铁块"),
                m("minecraft:iron_ingot", "铁锭"),
                m("mod:iron_ingot_tool", "铁锭工具"),
                m("mod:old_iron", "旧铁锭"),
                m("mod:other", "金锭")));

        assertEquals(List.of("minecraft:iron_ingot", "mod:iron_ingot_tool", "mod:old_iron"), ids(found));
    }

    @Test
    void anIdMatchesWhenNoNameDoesAndCaseIsIgnored() {
        ItemNames.Matches found = ItemNames.find("  RAIL ", Stream.of(
                m("minecraft:rail", "Rail"),
                m("minecraft:powered_rail", "Powered Rail"),
                m("mod:track", "Track"),
                m("mod:rail_cart", "Cart")));

        assertEquals(List.of("minecraft:rail", "minecraft:powered_rail", "mod:rail_cart"), ids(found));
    }

    @Test
    void searchesEachKeywordWithinTheSameNamespaceAndNormalizesSeparators() {
        var groups = ItemNames.search(List.of("IRON dust", "绿-宝石", "铜粉"), " Tech ", 12, Stream.of(
                m("other:iron_dust", "别的铁粉"), m("tech:iron-dust", "铁粉"),
                m("tech:gem", "绿 宝石"), m("technology:copper", "铜粉")));
        assertEquals(List.of("IRON dust", "绿-宝石", "铜粉"), groups.stream().map(ItemNames.ItemGroup::keyword).toList());
        assertEquals(Optional.of("tech:iron-dust"), groups.get(0).resolved());
        assertEquals(Optional.of("tech:gem"), groups.get(1).resolved());
        assertEquals(Optional.empty(), groups.get(2).resolved());
        assertEquals(List.of(), groups.get(2).items());
    }

    @Test
    void truncationDoesNotTurnAmbiguityIntoAUniqueMatchButAnExactIdResolves() {
        var groups = ItemNames.search(List.of("轨", "rail", "mod:rail"), "", 1, Stream.of(
                m("mod:rail", "轨"), m("minecraft:rail", "铁轨"), m("mod:rail_cart", "轨道车")));
        assertEquals(Optional.of(2), groups.get(0).omitted());
        assertEquals(Optional.empty(), groups.get(0).resolved());
        assertEquals(Optional.of("minecraft:rail"), groups.get(1).resolved());
        assertEquals(Optional.of("mod:rail"), groups.get(2).resolved());
    }

    @Test
    void refusesEmptyOrOversizedBatchesAndLimits() {
        assertThrows(ApiError.class, () -> ItemNames.search(List.of(" "), "", 12, Stream.empty()));
        assertThrows(ApiError.class, () -> ItemNames.search(List.of("rail"), "", 0, Stream.empty()));
        assertThrows(ApiError.class, () -> ItemNames.search(List.of("rail"), "", 65, Stream.empty()));
        assertThrows(ApiError.class, () -> ItemNames.search(
                java.util.Collections.nCopies(ItemNames.MAX_KEYWORDS + 1, "rail"), "", 1, Stream.empty()));
    }

    @Test
    void nothingMatchesAnEmptyQuery() {
        assertEquals(List.of(), ids(ItemNames.find("  ", Stream.of(m("minecraft:stone", "Stone")))));
    }

    @Test
    void theListIsCappedAndSaysHowManyMore() {
        List<ItemNames.Match> many = new ArrayList<>();
        for (int i = 0; i < ItemNames.MAX_MATCHES + 3; i++) {
            many.add(m("mod:ore_" + i, "Ore " + i));
        }

        ItemNames.Matches found = ItemNames.find("ore", many.stream());

        assertEquals(ItemNames.MAX_MATCHES, found.items().size());
        assertEquals(Optional.of(3), found.omitted());
    }
}
