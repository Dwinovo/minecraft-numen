package com.dwinovo.numen.api.publicbot;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 公共 AI 的虚拟主人:一个不对应任何真人的主人 UUID,她按主人存的一切(权限、偏好、计费、记忆)都记在它名下。
 *
 * <p>UUID 由固定字符串派生,<b>换掉这一句等于换一位主人</b>:已有的权限、偏好、同伴登记都会认不出来。它和
 * 公共模式外挂({@code numen_public})用的是同一个字符串,所以从外挂迁过来时旧数据照常认得。
 *
 * <p>线程:任意。
 */
public final class PublicOwner {

    /** 派生 UUID 的种子。改它等于换一位主人。 */
    private static final String SEED = "numen_public:server-owner";

    /** 这位虚拟主人。 */
    public static final UUID UUID = java.util.UUID.nameUUIDFromBytes(SEED.getBytes(StandardCharsets.UTF_8));

    private PublicOwner() {
    }

    /** 这个主人是不是那位虚拟主人。 */
    public static boolean is(UUID owner) {
        return UUID.equals(owner);
    }
}
