package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 让合成格出点名的那条配方:回答者的办法挨个试,出对了就停;不归它管的跳过,出错的只丢它自己那一条。 */
class GridRecipeTest {

    /** 结果格里现在是什么。 */
    private String slot = "";
    private final List<String> tried = new ArrayList<>();

    private GridRecipe making(String result) {
        return (body, menu, recipe) -> () -> {
            tried.add(result);
            slot = result;
        };
    }

    /** 按先后登记几个回答者,让格子出 {@code wanted},再都撤掉:这张表是全进程共用的。 */
    private boolean settle(String wanted, LinkedHashMap<String, GridRecipe> answerers) {
        List<Handle> handles = new ArrayList<>();
        try {
            answerers.forEach((name, answerer) -> handles.add(Questions.GRID_RECIPE.register(name, answerer)));
            return GridRecipe.settle(null, null, null, () -> slot.equals(wanted));
        } finally {
            handles.forEach(Handle::close);
        }
    }

    @Test
    void itTriesOneWayAfterAnotherAndStopsAtTheFirstThatWorks() {
        LinkedHashMap<String, GridRecipe> answerers = new LinkedHashMap<>();
        answerers.put("gt_other", making("rod"));
        answerers.put("gt_right", making("tear"));
        answerers.put("gt_late", making("rod"));
        assertTrue(settle("tear", answerers));
        assertEquals(List.of("rod", "tear"), tried);
        assertEquals("tear", slot);
    }

    @Test
    void aGridThatIsAlreadyRightIsLeftAlone() {
        slot = "tear";
        LinkedHashMap<String, GridRecipe> answerers = new LinkedHashMap<>();
        answerers.put("gt_other", making("rod"));
        assertTrue(settle("tear", answerers));
        assertEquals(List.of(), tried);
    }

    @Test
    void whoHasNoWayAndWhoThrowsAreSkipped() {
        LinkedHashMap<String, GridRecipe> answerers = new LinkedHashMap<>();
        answerers.put("gt_none", (body, menu, recipe) -> null);
        answerers.put("gt_broken", (body, menu, recipe) -> () -> {
            throw new IllegalStateException("broken");
        });
        answerers.put("gt_right", making("tear"));
        assertTrue(settle("tear", answerers));
    }

    @Test
    void whenNoWayWorksItSaysSo() {
        LinkedHashMap<String, GridRecipe> answerers = new LinkedHashMap<>();
        answerers.put("gt_other", making("rod"));
        assertFalse(settle("tear", answerers));
    }
}
