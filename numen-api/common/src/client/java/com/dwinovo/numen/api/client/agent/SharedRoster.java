package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.network.payload.SharedRosterPayload;
import java.util.List;
import java.util.UUID;

/** 可聊天的共享同伴,与自己的持久名册分开;没有绑定、密钥或历史。 */
public final class SharedRoster {
    private static List<SharedRosterPayload.Entry> entries = List.of();
    private SharedRoster() {}
    public static void replace(List<SharedRosterPayload.Entry> snapshot) { entries = List.copyOf(snapshot); }
    public static void clear() { entries = List.of(); }
    public static List<SharedRosterPayload.Entry> guests() { return entries.stream().filter(e -> !e.owned() && e.shared()).toList(); }
    public static boolean guest(UUID id) { return guests().stream().anyMatch(e -> e.uuid().equals(id)); }
    public static boolean enabled(UUID id) { return entries.stream().anyMatch(e -> e.uuid().equals(id) && e.shared()); }
    public static boolean publicChat(UUID id) { return entries.stream().anyMatch(e -> e.uuid().equals(id) && e.publicChat()); }
    public static String name(UUID id) { return guests().stream().filter(e -> e.uuid().equals(id)).map(SharedRosterPayload.Entry::name).findFirst().orElse(null); }
}
