package com.dwinovo.numen.api.client;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.client.command.ChatCommands;
import com.dwinovo.numen.api.client.community.CommunityAccount;
import com.dwinovo.numen.api.client.community.CommunityApi;
import com.dwinovo.numen.api.client.community.CommunityInstaller;
import com.dwinovo.numen.api.client.community.SystemCredentials;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.library.Fingerprint;
import com.dwinovo.numen.api.mind.ClientMachine;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;

import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * 这个客户端进程里那一份 {@link ClientMachine}:第一次用时建,之后一直在,不跟连接走。设置页、语音、连接上的大脑读的都是它。
 *
 * <p>线程:客户端主线程。
 */
public final class ClientMachines {

    private static ClientMachine machine;
    private static Community community;

    public record Community(CommunityApi api, CommunityAccount account, CommunityInstaller installer) {}

    /** 左栏会创建全部页,只有进入账号或社区才需要装配官网账号。 */
    public static Community community() {
        if (community == null) {
            ClientMachine local = get();
            CommunityApi api = CommunityApi.OFFICIAL;
            String instance = local.root().toAbsolutePath().normalize().toString();
            String key = "Numen/community/" + Fingerprint.sha256(instance.getBytes(StandardCharsets.UTF_8));
            CommunityAccount account = new CommunityAccount(api, SystemCredentials.local(), key,
                    url -> Minecraft.getInstance().execute(() -> Util.getPlatform().openUri(URI.create(url))));
            community = new Community(api, account, new CommunityInstaller(local::library, ChatCommands::builtIn));
        }
        return community;
    }

    private ClientMachines() {}

    /** 这台电脑的钥匙串、各库与偏好。 */
    public static ClientMachine get() {
        if (machine == null) {
            machine = new ClientMachine(Homes.clientDir(), NumenIo.lanes().io("client"),
                    Minecraft.getInstance());
        }
        return machine;
    }
}
