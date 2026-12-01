package com.dwinovo.numen.api.social;

import java.util.Comparator;
import java.util.Objects;

/**
 * 聊天里的一方:种类加一段不透明的编号。本模块不认识编号的格式,也不知道名字;
 * 人与同伴的区别只有一条——同伴有主人(经 {@link Directory} 问),人没有。
 */
public record Party(Kind kind, String id) implements Comparable<Party> {

    public enum Kind {
        PERSON,
        COMPANION
    }

    private static final Comparator<Party> ORDER = Comparator.comparing(Party::kind).thenComparing(Party::id);

    public Party {
        Objects.requireNonNull(kind, "kind");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("A party needs an id");
        }
    }

    public static Party person(String id) {
        return new Party(Kind.PERSON, id);
    }

    public static Party companion(String id) {
        return new Party(Kind.COMPANION, id);
    }

    public boolean isCompanion() {
        return kind == Kind.COMPANION;
    }

    /** 稳定的全序:同一对的两个写法排成同一个样子(申请去重、直聊找对)。 */
    @Override
    public int compareTo(Party other) {
        return ORDER.compare(this, other);
    }
}
