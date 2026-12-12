package com.dwinovo.numen.api.client.agent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Companion skin lookup, done the way vanilla TAB does it: skins live in the
 * connection's player-info table, NOT on the entity — companions are placed via
 * {@code PlayerList.placeNewPlayer} (the same path a real player joins by), so their info
 * entry persists at ANY distance while the entity itself is only synced within
 * tracking range. Resolving through the entity was the old bug: past tracking
 * range the avatar snapped back to the default Steve/Alex.
 *
 * <p>The last-known cache stays as a belt for transient windows (dimension hops,
 * brief re-login races); the default skin only ever shows for a companion whose
 * info entry has never been seen this session.
 */
public final class KnownSkins {

    private static final Map<UUID, ResourceLocation> LAST = new ConcurrentHashMap<>();

    private KnownSkins() {}

    /** The companion's skin: player-info table first (distance-independent, and
     *  remembered), else last known, else default. */
    public static ResourceLocation of(UUID uuid) {
        var conn = Minecraft.getInstance().getConnection();
        if (conn != null) {
            PlayerInfo info = conn.getPlayerInfo(uuid);
            if (info != null) {
                ResourceLocation s = info.getSkinLocation();   // 1.20.1:皮肤即贴图位置
                LAST.put(uuid, s);
                return s;
            }
        }
        ResourceLocation cached = LAST.get(uuid);
        return cached != null ? cached : DefaultPlayerSkin.getDefaultSkin(uuid);
    }

    /** Whether the companion's skin is the slim (Alex) model, read where {@link #of} reads the skin. */
    public static boolean slim(UUID uuid) {
        var conn = Minecraft.getInstance().getConnection();
        PlayerInfo info = conn == null ? null : conn.getPlayerInfo(uuid);
        return "slim".equals(info != null ? info.getModelName() : DefaultPlayerSkin.getSkinModelName(uuid));
    }

    /** World left — cached textures die with the connection. */
    public static void clear() {
        LAST.clear();
    }
}
