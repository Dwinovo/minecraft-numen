package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 这个世界见过的人:一个人一行,他的编号、最后一次登录时的名字、名字的小写(按名字找人用,有索引)、见到他的时刻。
 * 人的名字在服务端只有这一个出处:界面上、通知里、按名字找人,都从这里取,不去问档案缓存、也不扫玩家数据目录。同伴不在这里(她们的名字在名册上)。
 *
 * <p>人用一段不透明的文本标识(他的 UUID 的文本)。写操作接 {@link Tx},读操作接 {@link Reads}。
 */
public final class PeopleBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "people";

    public static final Schema SCHEMA = new Schema(COMPONENT, List.of(Step.sql(
            "CREATE TABLE IF NOT EXISTS people_seen ("
                    + "person VARCHAR(64) NOT NULL PRIMARY KEY, name VARCHAR(255) NOT NULL, name_key VARCHAR(255) NOT NULL, "
                    + "seen_at BIGINT NOT NULL)",
            "CREATE INDEX IF NOT EXISTS people_seen_by_name ON people_seen (name_key)")));

    /** 一个见过的人。 */
    public record Person(String person, String name) {
    }

    private PeopleBook() {
    }

    /** 记下这个人(他改了名就换成新的)。 */
    public static void put(Tx tx, String person, String name, long seenAt) {
        Upsert.into("people_seen").key("person", person).set("name", name).set("name_key", key(name)).set("seen_at", seenAt).apply(tx);
    }

    /** 叫这个名字的人(不分大小写)。名字改过的人只按新名字找得到。 */
    public static List<Person> find(Reads reads, String name) {
        return reads.query("SELECT person, name FROM people_seen WHERE name_key = ? ORDER BY person",
                r -> new Person(r.getString("person"), r.getString("name")), key(name));
    }

    /** 这些人的名字;没见过的不在表里。 */
    public static Map<String, String> names(Reads reads, Collection<String> people) {
        Map<String, String> names = new HashMap<>();
        if (people.isEmpty()) {
            return names;
        }
        String marks = String.join(", ", people.stream().map(person -> "?").toList());
        reads.query("SELECT person, name FROM people_seen WHERE person IN (" + marks + ")",
                r -> Map.entry(r.getString("person"), r.getString("name")), people.toArray())
                .forEach(entry -> names.put(entry.getKey(), entry.getValue()));
        return names;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
