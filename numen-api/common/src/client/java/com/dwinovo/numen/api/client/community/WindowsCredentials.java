package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.oauth.CredentialStore;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

import java.nio.charset.StandardCharsets;

import static com.dwinovo.numen.api.client.community.SystemCredentials.check;

/** Windows 凭据管理器。Generic 项只保留在当前用户的这台计算机上。 */
final class WindowsCredentials implements CredentialStore {
    private static final int GENERIC = 1;
    private static final int LOCAL_MACHINE = 2;
    private static final int NOT_FOUND = 1168;

    private interface Win extends StdCallLibrary {
        Win API = Native.load("Advapi32", Win.class);
        boolean CredReadW(WString target, int type, int flags, PointerByReference result);
        boolean CredWriteW(Credential data, int flags);
        boolean CredDeleteW(WString target, int type, int flags);
        void CredFree(Pointer data);
    }

    @Structure.FieldOrder({"flags", "type", "target", "comment", "writtenLow", "writtenHigh", "size", "blob",
            "persist", "count", "attributes", "alias", "user"})
    public static class Credential extends Structure {
        public int flags, type;
        public WString target;
        public Pointer comment;
        public int writtenLow, writtenHigh, size;
        public Pointer blob;
        public int persist, count;
        public Pointer attributes, alias;
        public WString user;

        public Credential() {}
        Credential(Pointer p) { super(p); read(); }
    }

    @Override public String get(String key) {
        var result = new PointerByReference();
        if (!Win.API.CredReadW(new WString(key), GENERIC, 0, result)) {
            check(Native.getLastError() == NOT_FOUND);
            return null;
        }
        try {
            var data = new Credential(result.getValue());
            return new String(data.blob.getByteArray(0, data.size), StandardCharsets.UTF_8);
        } finally {
            Win.API.CredFree(result.getValue());
        }
    }

    @Override public void put(String key, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try (Memory blob = new Memory(bytes.length)) {
            blob.write(0, bytes, 0, bytes.length);
            Credential data = new Credential();
            data.target = new WString(key);
            data.user = new WString("Numen");
            data.type = GENERIC;
            data.persist = LOCAL_MACHINE;
            data.size = bytes.length;
            data.blob = blob;
            check(Win.API.CredWriteW(data, 0));
            blob.clear();
        }
    }

    @Override public void remove(String key) {
        check(Win.API.CredDeleteW(new WString(key), GENERIC, 0) || Native.getLastError() == NOT_FOUND);
    }
}
