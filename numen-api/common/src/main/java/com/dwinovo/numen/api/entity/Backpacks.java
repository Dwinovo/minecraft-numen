package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.mixin.inject.ServerPlayerMenuAccessor;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.BackpackOpenPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * 一个人翻开她的背包。开法和原版翻马的背包一样:占他的下一个容器编号、告诉他的客户端开的是哪只的、把 {@link BackpackMenu} 挂到他身上,
 * 之后格子里的东西怎么同步、离远了怎么关都是原版容器的事。
 *
 * <p>关上的时候她身上多了少了什么,作为一件事告诉她:东西不是她哪次调用动的。
 */
public final class Backpacks {

    private Backpacks() {}

    /** 够不着她({@link BackpackMenu#reachable})就什么也不开。调用方先验过他能不能翻她的。 */
    public static void open(ServerPlayer viewer, NumenPlayer her) {
        if (!BackpackMenu.reachable(viewer, her)) {
            return;
        }
        if (viewer.containerMenu != viewer.inventoryMenu) {
            viewer.closeContainer();
        }
        ServerPlayerMenuAccessor menus = (ServerPlayerMenuAccessor) viewer;
        menus.numen$nextContainerCounter();
        int id = menus.numen$containerCounter();
        NumenNetwork.sendToPlayer(viewer, new BackpackOpenPayload(id, her.getId()));
        Belongings before = Belongings.of(her);
        viewer.containerMenu = new BackpackMenu(id, viewer.getInventory(), her.getInventory(), her, () -> {
            String change = before.itemChange(her);
            if (!change.isEmpty()) {
                NumenEvents.backpackHandled(her, viewer, change);
            }
        });
        menus.numen$initMenu(viewer.containerMenu);
    }
}
