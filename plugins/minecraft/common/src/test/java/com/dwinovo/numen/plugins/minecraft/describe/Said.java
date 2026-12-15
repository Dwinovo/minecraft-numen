package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.sdk.LuaCodecs;

import java.util.Map;

/** 回答者交回的 record 写成脚本的值(字段名到值):和登记之后她读到的是同一份;没话说(null)是空表。 */
final class Said {

    private Said() {}

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Map<String, Object> of(Record said) {
        return said == null ? Map.of() : LuaCodecs.fieldsOf((Class) said.getClass(), "minecraft").write(said);
    }
}
