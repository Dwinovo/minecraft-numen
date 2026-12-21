package com.dwinovo.numen.api.config;

import com.dwinovo.numen.api.Constants;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;

/**
 * 原版的 {@link PermissionCheck.Require} 反过来:来源<b>没有</b>某一项权限才通过。指令节点的 {@code requires} 只看权限集,
 * "这个来源不是她"靠她的权限集里带着一项标记({@link Authority#COMPANION}),由这一道检查把她挡在外面。
 *
 * <p>检查类型登记进 {@code PERMISSION_CHECK_TYPE}:原版的指令报告({@code --reports})按这张表的编码写出每个节点的 {@code requires},
 * 没登记就写不出 {@code /numen}。指令节点的 {@code requires} 平时只在本地求值,发给客户端的指令包只带"受限"一个标志。
 */
public record Lacks(Permission permission) implements PermissionCheck {

    /** 检查类型在 {@code PERMISSION_CHECK_TYPE} 里的名字;两个加载器各在自己的登记时机里用它登记 {@link #MAP_CODEC}。 */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "lacks");

    public static final MapCodec<Lacks> MAP_CODEC = RecordCodecBuilder.mapCodec(
            i -> i.group(Permission.CODEC.fieldOf("permission").forGetter(Lacks::permission)).apply(i, Lacks::new));

    @Override
    public boolean check(PermissionSet source) {
        return !source.hasPermission(permission);
    }

    @Override
    public MapCodec<Lacks> codec() {
        return MAP_CODEC;
    }
}
