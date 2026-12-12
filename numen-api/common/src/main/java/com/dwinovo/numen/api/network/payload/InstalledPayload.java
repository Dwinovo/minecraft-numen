package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import net.minecraft.network.FriendlyByteBuf;
import com.dwinovo.numen.api.network.NumenPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * "这个客户端装着 Numen"的凭据:登录阶段(进世界之前)被问到的一个下行频道,<b>从不发包</b>。装着 Numen 的客户端启动时登记它,服务端在登录阶段
 * 就它向连上来的客户端发一条查询,客户端没登记(回"不理解")就当场拒绝({@code INetworkChannel#requireOnClient})。协议版本不在这里对——那是进世界之后
 * {@link ServerHelloPayload} 与 {@link HelloPayload} 的事。
 */
public record InstalledPayload() implements NumenPayload {

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "installed");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
    }

    public static InstalledPayload read(FriendlyByteBuf buf) {
        return new InstalledPayload();
    }
}
