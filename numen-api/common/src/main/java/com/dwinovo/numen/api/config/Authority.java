package com.dwinovo.numen.api.config;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import net.minecraft.server.level.ServerPlayer;

/**
 * 谁能改服务器上的配置(模型档案与 key、外部大脑、代理、默认人设)。配置的读写入口、界面都问这里,工具和界面里不另写;
 * 判据本身由平台服务给({@link com.dwinovo.numen.api.platform.services.IPermissions}):是单人游戏的房主或 op 4 级。
 *
 * <p>和权限层({@code com.dwinovo.numen.api.permission},管她能不能动世界)是两回事:这里管的是人。
 */
public final class Authority {

    /** 她的权限集里带着的标记:这个来源是同伴的身体。指令里"只给玩家"的格子用 {@link Lacks} 把有它的挡在外面。 */
    public static final net.minecraft.server.permissions.Permission COMPANION = net.minecraft.server.permissions.Permission.Atom
            .create(net.minecraft.resources.Identifier.fromNamespaceAndPath(com.dwinovo.numen.api.Constants.MOD_ID, "companion"));

    private Authority() {}

    public static boolean isAdmin(ServerPlayer player) {
        return Services.permissions().isAdmin(player.createCommandSourceStack());
    }

    /**
     * 她跑命令时的权限:只取她主人的({@link NumenPlayer#getOwnerUuid}),她自己在不在 op 名单里不起作用——否则服主给她开了 op,
     * 谁都能借她跑 op 命令。主人离线也成立;没有主人是最低一档。她的指令源({@link NumenPlayer#createCommandSourceStack})、
     * 指令解析与补全都取这个权限,判据只在这里(平台服务 {@code IPermissions.commandPermissions}),再带上标记 {@link #COMPANION}。
     */
    public static net.minecraft.server.permissions.PermissionSet commandPermissions(NumenPlayer her) {
        return Services.permissions().commandPermissions(her.level().getServer(), her.getOwnerUuid())
                .union(permission -> permission.equals(COMPANION));
    }
}
