package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IPermissions;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.IntPredicate;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.players.NameAndId;

/** {@link IPermissions} 的模组实现(Fabric、NeoForge 共用):房主,或 op 等级。 */
public final class ModPermissions implements IPermissions {

    /** 管理员要的 op 等级:最高一级。key 花服主的钱,所以不放到 2、3 级。 */
    private static final int ADMIN_LEVEL = 4;

    /** 原版"游戏管理"一档({@code /gamemode}、{@code /give} 的等级)。这一条判据只在这里:指令节点的 {@code requires} 与 {@link #isGameMaster} 都用它。 */
    static final PermissionCheck GAME_MASTER = CommandPermissionLevels.LEVEL_GAMEMASTERS;

    /** 单人游戏的房主,或 op 等级够。 */
    @Override
    public boolean isAdmin(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        boolean singleplayerOwner = player != null && source.getServer().isSingleplayerOwner(new net.minecraft.server.players.NameAndId(player.getGameProfile()));
        return isAdmin(singleplayerOwner, levels(source));
    }

    /** 判据本身:房主,或 op 等级够({@code hasLevel} 问"有没有这一级")。 */
    static boolean isAdmin(boolean singleplayerOwner, IntPredicate hasLevel) {
        return singleplayerOwner || hasLevel.test(ADMIN_LEVEL);
    }

    @Override
    public PermissionCheck gameMaster() {
        return GAME_MASTER;
    }

    /** 这个来源的权限够不够某一档 op 等级。 */
    private static IntPredicate levels(CommandSourceStack source) {
        return level -> source.permissions().hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(
                net.minecraft.server.permissions.PermissionLevel.byId(level)));
    }
}
