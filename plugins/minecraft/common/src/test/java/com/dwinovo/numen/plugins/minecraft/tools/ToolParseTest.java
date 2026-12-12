package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 方块名的读法:认得的展开成方块,一个也认不得时说哪几个、并列出名字里含这个词的方块。 */
@Tag("mc")
class ToolParseTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void knownIdsAreReadAndUnknownOnesAreSkippedWhenAnyIsKnown() {
        assertEquals(Set.of(Blocks.IRON_ORE), ToolParse.parseBlocks(List.of("minecraft:iron_ore", "bed")));
    }

    @Test
    void aWordThatNamesNothingListsTheBlocksWhoseNameHoldsIt() {
        ApiError error = assertThrows(ApiError.class, () -> ToolParse.parseBlocks(List.of("bed")));
        assertEquals(ErrorKind.BAD_ARGUMENT, error.kind());
        assertTrue(error.getMessage().startsWith("none of [bed] is a block id or a #tag of blocks; close names: "),
                error.getMessage());
        assertTrue(error.getMessage().contains("minecraft:red_bed"), error.getMessage());
        assertEquals(8, error.getMessage().substring(error.getMessage().indexOf("close names: ") + 13).split(", ").length,
                "只列有限几个");
    }

    @Test
    void aMisspelledIdNamesTheClosestOne() {
        ApiError error = assertThrows(ApiError.class, () -> ToolParse.parseBlocks(List.of("minecraft:irn_ore")));
        assertTrue(error.getMessage().endsWith("close names: minecraft:iron_ore"), error.getMessage());
    }

    @Test
    void nothingCloseAddsNoSuggestion() {
        ApiError error = assertThrows(ApiError.class, () -> ToolParse.parseBlocks(List.of("qqqqqqqqqqqq")));
        assertFalse(error.getMessage().contains("close names"), error.getMessage());
    }
}
