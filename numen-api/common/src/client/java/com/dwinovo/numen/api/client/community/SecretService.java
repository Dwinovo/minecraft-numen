package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.oauth.CredentialStore;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import static com.dwinovo.numen.api.client.community.SystemCredentials.check;

/** Linux 桌面的 Secret Service。直接经 libsecret 调用,不把令牌放进命令行或环境。 */
final class SecretService implements CredentialStore {
    private interface Secret extends Library {
        Secret API = Native.load("secret-1", Secret.class);
        Pointer SCHEMA = API.secret_schema_new("cn.numenai.Minecraft", 0, "instance", 0);

        Pointer secret_schema_new(String name, int flags, Object... attributes);
        Pointer secret_password_lookup_sync(Pointer schema, Pointer cancel, PointerByReference error, Object... attributes);
        int secret_password_store_sync(Pointer schema, String collection, String label, String password, Pointer cancel,
                                       PointerByReference error, Object... attributes);
        int secret_password_clear_sync(Pointer schema, Pointer cancel, PointerByReference error, Object... attributes);
        void secret_password_free(Pointer password);
    }

    private interface GLib extends Library {
        GLib API = Native.load("glib-2.0", GLib.class);
        void g_error_free(Pointer error);
    }

    private void verify(PointerByReference error) {
        if (error.getValue() != null) {
            GLib.API.g_error_free(error.getValue());
            throw new IllegalStateException("Secret Service unavailable");
        }
    }

    @Override public String get(String key) {
        var error = new PointerByReference();
        Pointer data = Secret.API.secret_password_lookup_sync(Secret.SCHEMA, null, error, "instance", key);
        verify(error);
        if (data == null) return null;
        try {
            return data.getString(0, "UTF-8");
        } finally {
            Secret.API.secret_password_free(data);
        }
    }

    @Override public void put(String key, String value) {
        var error = new PointerByReference();
        int stored = Secret.API.secret_password_store_sync(Secret.SCHEMA, null, "Numen", value, null, error,
                "instance", key);
        verify(error);
        check(stored != 0);
    }

    @Override public void remove(String key) {
        var error = new PointerByReference();
        Secret.API.secret_password_clear_sync(Secret.SCHEMA, null, error, "instance", key);
        verify(error);
    }
}
