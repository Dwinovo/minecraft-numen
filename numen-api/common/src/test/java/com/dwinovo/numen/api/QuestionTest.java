package com.dwinovo.numen.api;

import com.dwinovo.numen.api.agent.scope.Handle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 一个问题的回答者:各有名字,按登记先后排;句柄只撤自己登记的那一条,撤两次等于撤一次,撤掉的名字可以再登记。 */
class QuestionTest {

    @Test
    void answerersComeInRegistrationOrderAndAHandleWithdrawsOnlyItsOwn() {
        Question<String> question = Question.of("gt:order");
        Handle first = question.register("zeta", "a");
        question.register("alpha", "b");
        assertEquals(List.of("zeta", "alpha"), List.copyOf(question.answerers().keySet()));
        assertEquals(Map.of("zeta", "a", "alpha", "b"), question.answerers());
        first.close();
        first.close();
        assertEquals(Map.of("alpha", "b"), question.answerers());
        question.register("zeta", "c");
        assertEquals(List.of("alpha", "zeta"), List.copyOf(question.answerers().keySet()));
        first.close();
        assertEquals("c", question.answerers().get("zeta"), "a spent handle does not take the next holder of its name");
    }

    @Test
    void aFieldTheQuestionKeepsForItselfOrAnotherOwnsCannotBeRegistered() {
        Question<List<String>> question = Question.of("gt:taken", java.util.Set.of("mine"), fields -> fields);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> question.register("a", List.of("ok", "mine")));
        assertEquals("question gt:taken keeps the name 'mine' for itself", refused.getMessage());
        assertEquals(Map.of(), question.answerers(), "a refused registration registers nothing");
        Handle owner = question.register("b", List.of("yours"));
        refused = assertThrows(IllegalArgumentException.class, () -> question.register("c", List.of("yours")));
        assertEquals("question gt:taken: the field 'yours' is already answered by 'b'", refused.getMessage());
        owner.close();
        question.register("c", List.of("yours"));
        assertEquals(List.of("c"), List.copyOf(question.answerers().keySet()), "a withdrawn answerer frees its fields");
    }

    @Test
    void askingAroundGoesInRegistrationOrderSkipsSilenceAndLosesOnlyAFailure() {
        Question<String> question = Question.of("gt:around");
        question.register("zeta", "z");
        question.register("mute", "");
        question.register("broken", "!");
        question.register("alpha", "a");
        List<String> heard = new java.util.ArrayList<>();
        question.askAround(answerer -> {
            if (answerer.equals("!")) {
                throw new IllegalStateException("broken");
            }
            return answerer.isEmpty() ? null : answerer.toUpperCase();
        }, (name, said) -> heard.add(name + "=" + said));
        assertEquals(List.of("zeta=Z", "alpha=A"), heard);
    }

    @Test
    void askingAroundACallersOwnSnapshotNeedsNoRegisteredQuestion() {
        List<Integer> heard = new java.util.ArrayList<>();
        Question.askAround("gt:snapshot", new java.util.LinkedHashMap<>(Map.of("one", 1)), n -> n + 1,
                (name, said) -> heard.add(said));
        assertEquals(List.of(2), heard);
    }

    @Test
    void theRevisionGrowsWhenAnAnswererIsRegisteredOrWithdrawnAndOnlyThen() {
        Question<String> question = Question.of("gt:revision");
        long start = question.revision();
        Handle first = question.register("alpha", "a");
        assertEquals(start + 1, question.revision(), "registering");
        assertThrows(IllegalArgumentException.class, () -> question.register("alpha", "b"));
        assertEquals(start + 1, question.revision(), "a refused registration changes nothing");
        first.close();
        assertEquals(start + 2, question.revision(), "withdrawing");
        first.close();
        assertEquals(start + 2, question.revision(), "a spent handle changes nothing");
    }

    @Test
    void aQuestionNeedsAnId() {
        assertThrows(IllegalArgumentException.class, () -> Question.of(" "));
    }
}
