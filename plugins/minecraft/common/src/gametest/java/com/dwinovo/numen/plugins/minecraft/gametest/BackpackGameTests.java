package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.BackpackMenu;
import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.network.payload.BackpackRequestPayload;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/** 主人翻她的背包:够得着才开得开,Shift 点一下两边互送、穿得上的穿上,关上之后她收到一条说身上变了什么的事件。 */
public class BackpackGameTests {

    @BeforeBatch(batch = "numen_backpack")
    public static void prepareBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 这只背包的这一格在容器里是第几格。 */
    private static int slotOf(ServerPlayer viewer, Container inventory, int slot) {
        for (Slot s : viewer.containerMenu.slots) {
            if (s.container == inventory && s.getContainerSlot() == slot) {
                return s.index;
            }
        }
        throw new IllegalStateException("no slot " + slot + " of that inventory in the open container");
    }

    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_backpack")
    public static void the_owner_moves_things_through_her_backpack_and_she_is_told(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_carrier", new BlockPos(8, 2, 8), false);
        companion.getInventory().setItem(0, new ItemStack(Items.BUCKET));
        ServerPlayer owner = presentOwner(helper, companion, "gametest_packer");
        owner.getInventory().setItem(0, new ItemStack(Items.BREAD, 9));
        owner.getInventory().setItem(1, new ItemStack(Items.IRON_HELMET));

        // 站在场地角上,够不着她:开不开
        BackpackRequestPayload.handle(new BackpackRequestPayload(companion.getUUID()), owner);
        Checks.assertTrue(helper, owner.containerMenu == owner.inventoryMenu, "her backpack opened from out of reach");

        owner.teleportTo(helper.getLevel(), companion.getX() + 1, companion.getY(), companion.getZ(), java.util.Set.of(), 0f, 0f, true);
        BackpackRequestPayload.handle(new BackpackRequestPayload(companion.getUUID()), owner);
        Checks.assertTrue(helper, owner.containerMenu instanceof BackpackMenu, "her backpack did not open next to her");
        for (int given : new int[] {0, 1}) {
            owner.containerMenu.clicked(slotOf(owner, owner.getInventory(), given), 0, ContainerInput.QUICK_MOVE, owner);
        }
        owner.containerMenu.clicked(slotOf(owner, companion.getInventory(), 0), 0, ContainerInput.QUICK_MOVE, owner);
        owner.closeContainer();

        Checks.assertTrue(helper, companion.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET), "she is not wearing the helmet");
        Checks.assertTrue(helper, companion.getInventory().countItem(Items.BREAD) == 9, "the bread did not reach her");
        Checks.assertTrue(helper, owner.getInventory().countItem(Items.BUCKET) == 1, "her bucket did not reach the owner");
        List<String> told = events(companion).stream().filter(e -> EventTypes.BACKPACK_HANDLED.equals(e.type()))
                .map(com.dwinovo.numen.api.agent.inbox.EventQueue.Entry::text).toList();
        Checks.assertTrue(helper, told.size() == 1 && told.get(0).contains("-1 minecraft:bucket")
                        && told.get(0).contains("+9 minecraft:bread") && told.get(0).contains("+1 minecraft:iron_helmet"),
                "not one backpack_handled event with what changed: " + told);
        com.dwinovo.numen.plugins.minecraft.Constants.LOG.info("[numen-sample] backpack handled event -> {}", told.get(0));
        CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        helper.succeed();
    }
}
