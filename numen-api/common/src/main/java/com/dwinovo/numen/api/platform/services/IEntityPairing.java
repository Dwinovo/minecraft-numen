package com.dwinovo.numen.api.platform.services;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Consumer;

/**
 * 原版一只实体"进入一位玩家的视野"时发给他的那批包({@code ServerEntity#sendPairingData}):出场、同步数据、装备、属性、乘客……
 * 加载器各自改了这个方法的收包参数(NeoForge 的收包器还收自定义载荷),公共代码够不着同一个签名,所以经这个服务调:
 * 取包的逻辑只有原版那一份,这里只管把包交出来。
 */
public interface IEntityPairing {

    /** 这只实体进入 {@code to} 的视野时原版发的包,按发出的顺序交给 {@code out}。只读:不发给任何人,不动实体。 */
    void send(ServerEntity entity, ServerPlayer to, Consumer<Packet<? super ClientGamePacketListener>> out);
}
