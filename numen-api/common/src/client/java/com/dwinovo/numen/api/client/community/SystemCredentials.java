package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.oauth.CredentialStore;
import com.sun.jna.Platform;

/** 系统库只在读写时加载。没有可用的安全存储时,账号层会标明只在当前进程登录。 */
public final class SystemCredentials {
    private SystemCredentials() {}

    public static CredentialStore local() {
        if (Platform.isWindows()) return new WindowsCredentials();
        if (Platform.isMac()) return new MacCredentials();
        return new SecretService();
    }

    static void check(boolean ok) {
        if (!ok) throw new IllegalStateException("System credential store unavailable");
    }
}
