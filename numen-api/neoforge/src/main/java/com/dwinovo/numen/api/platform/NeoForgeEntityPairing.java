package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IEntityPairing;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.bundle.PacketAndPayloadAcceptor;

import java.util.function.Consumer;

/** NeoForge 的 {@link IEntityPairing}:原版的方法在这里收的是 {@link PacketAndPayloadAcceptor},它把载荷也包成包交出来,一并交给 {@code out}。 */
public final class NeoForgeEntityPairing implements IEntityPairing {

    @Override
    public void send(ServerEntity entity, ServerPlayer to, Consumer<Packet<? super ClientGamePacketListener>> out) {
        entity.sendPairingData(to, new PacketAndPayloadAcceptor<>(out));
    }
}
