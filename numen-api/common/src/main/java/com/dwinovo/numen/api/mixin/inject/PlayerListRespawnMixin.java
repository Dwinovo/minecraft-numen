package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 原版重生({@code PlayerList.respawn})要造一个新的 {@code ServerPlayer} 顶替死了的那个;死的是她,造出来的也得是 {@link NumenPlayer}。
 * 她的重生由 {@code FakeClient#respawn} 代发 {@code PERFORM_RESPAWN} 触发,后面的一切(重生点规则、掉落与经验、发包)都是原版的。
 *
 * <p>只管她自己的重生,死的不是她就照原版造。这个版本没有 MixinExtras,换构造只能用 {@code @Redirect},一处只容得下一个,
 * 别的模组也重定向这里就会冲突。
 */
@Mixin(PlayerList.class)
public abstract class PlayerListRespawnMixin {

    @Redirect(method = "respawn", at = @At(value = "NEW",
            target = "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/server/level/ServerLevel;"
                    + "Lcom/mojang/authlib/GameProfile;Lnet/minecraft/server/level/ClientInformation;)"
                    + "Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer numen$respawnedBody(MinecraftServer server, ServerLevel level, GameProfile profile,
                                             ClientInformation information, ServerPlayer died,
                                             boolean keepInventory) {
        return died instanceof NumenPlayer ? new NumenPlayer(server, level, profile, information)
                : new ServerPlayer(server, level, profile, information);
    }
}
