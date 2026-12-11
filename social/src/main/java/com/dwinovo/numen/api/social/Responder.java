package com.dwinovo.numen.api.social;

import java.util.Objects;

/**
 * 群里没有点名时谁回:领头的一只({@link Mode#LEAD},带她的编号)、全体、或者只有被点名的。
 * 只在人发言又没点名时用到,见 {@link Wake}。
 */
public record Responder(Mode mode, String lead) {

    public enum Mode {
        LEAD,
        EVERYONE,
        MENTIONS
    }

    private static final Responder EVERYONE = new Responder(Mode.EVERYONE, null);
    private static final Responder MENTIONS = new Responder(Mode.MENTIONS, null);

    public Responder {
        Objects.requireNonNull(mode, "mode");
        if ((mode == Mode.LEAD) != (lead != null)) {
            throw new IllegalArgumentException("Only the LEAD mode carries a lead companion");
        }
    }

    /** 群的默认设置。 */
    public static Responder everyone() {
        return EVERYONE;
    }

    public static Responder mentions() {
        return MENTIONS;
    }

    public static Responder lead(String companion) {
        return new Responder(Mode.LEAD, companion);
    }
}
