package com.dwinovo.numen.api.client.community;

import java.nio.file.Path;

/** 给界面翻译的原因。冲突位置只供定位文件,不混进文案参数。 */
public final class CommunityFailure extends RuntimeException {
    public enum Reason {
        INVALID, LOGIN, DENIED, SCOPE, RESTRICTED, UNAVAILABLE, LIMIT, OFFLINE, PACKAGE, CONFLICT, COMMAND, DISK, STORAGE
    }

    public final Reason reason;
    public final String detail;
    public final Path conflict;

    public CommunityFailure(Reason reason) {
        this(reason, "");
    }

    CommunityFailure(Reason reason, String detail) {
        this(reason, detail, null);
    }

    static CommunityFailure conflict(Path entry) {
        return new CommunityFailure(Reason.CONFLICT, "", entry);
    }

    private CommunityFailure(Reason reason, String detail, Path conflict) {
        super(reason.name());
        this.reason = reason;
        this.detail = detail;
        this.conflict = conflict;
    }
}
