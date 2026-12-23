package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.Questions;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.function.BooleanSupplier;

/**
 * "想让这个合成格出这条配方,有什么办法"的一个回答者。料相同的配方可以不止一条,格里出哪一条由谁说了算各家不同(原版看给它的优先配方,
 * 有的模组看玩家在它的按钮上选了哪条),所以问一圈。
 *
 * <pre>{@code
 * numen.answer(Questions.GRID_RECIPE, "my_chooser", (body, menu, recipe) -> {
 *     MyChoice choice = MyChoice.of(body);
 *     return choice == null ? null : () -> {      // null:这个格子不归我管
 *         choice.select(recipe);
 *         menu.slotsChanged(body.getInventory());
 *     };
 * });
 * }</pre>
 *
 * <p>规矩:回答时只交出办法,不动格子;办法跑一次,结果格就照这条配方当场重算好。办法只管结果格里显示什么,不拿成品、不动料。用不用、
 * 灵不灵由问的一方看结果格定,挨个试到出对为止,所以回答之间不讲先后,也不用管别人怎么答。抛了异常只丢你这一条、记进日志。
 *
 * <p>线程:在服务端主线程上被叫,料已经摆好。连着合几份时,每拿走一份问一次。
 */
@FunctionalInterface
public interface GridRecipe {

    /**
     * @param body   在合成的那具身体
     * @param menu   合成格所在的界面,料已经摆好
     * @param recipe 要出的那条配方
     * @return 让结果格照这条配方重算的办法;没有办法是 null
     */
    Runnable way(ServerPlayer body, AbstractContainerMenu menu, RecipeHolder<CraftingRecipe> recipe);

    /**
     * 让这个格子出这条配方:先看一眼(界面在料摆上时自己就算过),不对就把回答者的办法挨个试,试一个看一眼,{@code settled} 说出对了就停。
     *
     * @param settled 结果格里现在是不是要的那一样
     * @return 出对了没有
     */
    static boolean settle(ServerPlayer body, AbstractContainerMenu menu, RecipeHolder<CraftingRecipe> recipe,
                          BooleanSupplier settled) {
        boolean[] done = {settled.getAsBoolean()};
        // 办法在问的这一步里跑:它抛了异常和回答时抛的一样,只丢它这一条
        Questions.GRID_RECIPE.askAround(answerer -> {
            Runnable way = done[0] ? null : answerer.way(body, menu, recipe);
            if (way == null) {
                return null;
            }
            way.run();
            return settled.getAsBoolean();
        }, (name, right) -> done[0] = right);
        return done[0];
    }
}
