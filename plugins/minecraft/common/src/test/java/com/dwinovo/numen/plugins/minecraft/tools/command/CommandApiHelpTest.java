package com.dwinovo.numen.plugins.minecraft.tools.command;

import net.minecraft.commands.Commands;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.arguments.IntegerArgument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 她要的帮助是指令树对某条指令的说明,直接从调度器读:树上有没有叫 {@code help} 的指令、它是谁的,都不相干。 */
class CommandApiHelpTest {

    /** 一棵没有任何 {@code help} 的树:{@code give <count>},{@code time} 带两个子指令。 */
    private static SuggestionBox tree() {
        return new Commands(dispatcher -> {
            dispatcher.register(Commands.literal("give").then(Commands.argument("count", IntegerArgument.integer(1))
                    .executes(ctx -> 1)));
            dispatcher.register(Commands.literal("time").then(Commands.literal("query").executes(ctx -> 1))
                    .then(Commands.literal("set").executes(ctx -> 1)));
        }).suggestionBox();
    }

    @Test
    void withoutACommandItListsTheUsageOfEveryCommandOnTheTree() {
        List<String> usage = BrigadierHelp.usage(tree(), "", new TestHer(0));

        assertEquals(List.of("/give <count>", "/time (query|set)"), usage);
    }

    @Test
    void withACommandItGivesTheUsageBelowTheWrittenPart() {
        assertEquals(List.of("/give <count>"), BrigadierHelp.usage(tree(), "give", new TestHer(0)));
        assertEquals(List.of("/time query", "/time set"), BrigadierHelp.usage(tree(), "time", new TestHer(0)));
    }

    @Test
    void aCommandTheTreeDoesNotHaveIsNoHelp() {
        assertNull(BrigadierHelp.usage(tree(), "nosuchcommand", new TestHer(0)));
    }
}
