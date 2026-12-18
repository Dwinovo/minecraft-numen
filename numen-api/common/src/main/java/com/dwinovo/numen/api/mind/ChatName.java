package com.dwinovo.numen.api.mind;

/**
 * 聊天框里她发言时用的名字:人设名(默认,保持既有行为)或同伴注册名。
 */
public enum ChatName {
    PERSONA("persona"),
    COMPANION("companion");

    private final String wire;

    ChatName(String wire) {
        this.wire = wire;
    }

    /** 线上、偏好文件里这一项的值。 */
    public String wire() {
        return wire;
    }

    /** 认不出来的值回落到默认的 {@link #PERSONA}。 */
    public static ChatName parse(String wire) {
        for (ChatName name : values()) {
            if (name.wire.equals(wire)) {
                return name;
            }
        }
        return PERSONA;
    }
}
