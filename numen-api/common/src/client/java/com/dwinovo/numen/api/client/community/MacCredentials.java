package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.oauth.CredentialStore;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import java.nio.charset.StandardCharsets;

import static com.dwinovo.numen.api.client.community.SystemCredentials.check;

/** macOS 登录钥匙串。轮换时在现有项上修改,不先删再建。 */
final class MacCredentials implements CredentialStore {
    private static final byte[] SERVICE = "cn.numenai.minecraft".getBytes(StandardCharsets.UTF_8);
    private static final int NOT_FOUND = -25300;

    private interface Security extends Library {
        Security API = Native.load("Security", Security.class);
        int SecKeychainFindGenericPassword(Pointer keychain, int sl, byte[] service, int al, byte[] account,
                                           IntByReference length, PointerByReference data, PointerByReference item);
        int SecKeychainAddGenericPassword(Pointer keychain, int sl, byte[] service, int al, byte[] account,
                                          int length, byte[] data, PointerByReference item);
        int SecKeychainItemModifyAttributesAndData(Pointer item, Pointer attrs, int length, byte[] data);
        int SecKeychainItemDelete(Pointer item);
        int SecKeychainItemFreeContent(Pointer attrs, Pointer data);
    }

    private interface Foundation extends Library {
        Foundation API = Native.load("CoreFoundation", Foundation.class);
        void CFRelease(Pointer object);
    }

    private boolean find(byte[] key, IntByReference length, PointerByReference data, PointerByReference item) {
        int status = Security.API.SecKeychainFindGenericPassword(null, SERVICE.length, SERVICE, key.length, key,
                length, data, item);
        check(status == 0 || status == NOT_FOUND);
        return status == 0;
    }

    @Override public String get(String key) {
        var length = new IntByReference();
        var data = new PointerByReference();
        if (!find(key.getBytes(StandardCharsets.UTF_8), length, data, null)) return null;
        try {
            return new String(data.getValue().getByteArray(0, length.getValue()), StandardCharsets.UTF_8);
        } finally {
            Security.API.SecKeychainItemFreeContent(null, data.getValue());
        }
    }

    @Override public void put(String key, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        byte[] account = key.getBytes(StandardCharsets.UTF_8);
        var item = new PointerByReference();
        if (!find(account, null, null, item)) {
            check(Security.API.SecKeychainAddGenericPassword(null, SERVICE.length, SERVICE, account.length, account,
                    bytes.length, bytes, null) == 0);
            return;
        }
        try {
            check(Security.API.SecKeychainItemModifyAttributesAndData(item.getValue(), null, bytes.length, bytes) == 0);
        } finally {
            Foundation.API.CFRelease(item.getValue());
        }
    }

    @Override public void remove(String key) {
        var item = new PointerByReference();
        if (!find(key.getBytes(StandardCharsets.UTF_8), null, null, item)) return;
        try {
            check(Security.API.SecKeychainItemDelete(item.getValue()) == 0);
        } finally {
            Foundation.API.CFRelease(item.getValue());
        }
    }
}
