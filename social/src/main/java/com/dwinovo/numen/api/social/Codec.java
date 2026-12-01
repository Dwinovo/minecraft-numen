package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Rows;

/** 一方在表里的存法:两列 {@code <前缀>_kind}、{@code <前缀>_id}。读写一方的只有这一处。 */
final class Codec {

    private Codec() {
    }

    static Party party(Rows row, String prefix) {
        return new Party(Party.Kind.valueOf(row.getString(prefix + "_kind")), row.getString(prefix + "_id"));
    }

    /** 两列都是 NULL 就是没有这一方。 */
    static Party optionalParty(Rows row, String prefix) {
        return row.isNull(prefix + "_kind") ? null : party(row, prefix);
    }

    static String kind(Party party) {
        return party == null ? null : party.kind().name();
    }

    static String id(Party party) {
        return party == null ? null : party.id();
    }
}
