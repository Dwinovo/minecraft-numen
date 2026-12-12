package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IEntityPairing;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Consumer;

/** Fabric 的 {@link IEntityPairing}:原版的方法收的就是 {@code Consumer}。 */
public final class FabricEntityPairing implements IEntityPairing {

    @Override
    public void send(ServerEntity entity, ServerPlayer to, Consumer<Packet<? super ClientGamePacketListener>> out) {
        entity.sendPairingData(to, packet -> out.accept(packet));
    }
}
