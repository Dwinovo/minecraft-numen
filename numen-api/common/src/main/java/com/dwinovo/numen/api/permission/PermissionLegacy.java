package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Settings;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 有数据库以前的权限设置:每位主人一份存档数据 {@code numen_permissions_<主人 UUID>},里面 {@code companions} 一张表,
 * 同伴 UUID → {@code tiers}(动作词 → 档位词)与 {@code names}(动作词 → 名字列表)。这里把它读出来、交给 {@link PermissionBook},
 * 是账的库结构里"带进旧数据"的那一步({@link #importFrom})。
 *
 * <p>读不通的内容(写着此刻不认得的动作与档位的项、不是 UUID 的同伴键,和更早的规则、模式那一种存档)记一条错误日志、不带进来;
 * 别的项照读。旧文件不动。
 */
public final class PermissionLegacy {

    /** 存档数据的名字前缀,后面接主人的 UUID。 */
    static final String PREFIX = "numen_permissions_";
    private static final String COMPANIONS = "companions";
    private static final String TIERS = "tiers";
    private static final String NAMES = "names";
    /** 更早的存档里的顶层键:规则表、模式与命中账。 */
    private static final List<String> OLD_KEYS = List.of("modes", "deny", "ask", "allow", "hits");

    private PermissionLegacy() {}

    /**
     * 把所有旧文件里的设置写进账。每份设置整份换进去({@link PermissionBook#replace}),所以同一批文件跑几次行都一样。
     * 文件读不通是整步失败:库开不了,比悄悄丢掉主人的设置好查。
     */
    public static Step importFrom(LegacySavedData files) {
        return tx -> {
            for (String name : files.names(PREFIX)) {
                UUID owner;
                try {
                    owner = UUID.fromString(name.substring(PREFIX.length()));
                } catch (IllegalArgumentException e) {
                    Constants.LOG.error("[numen-permission] the saved data '{}' is not named for an owner id; it is not imported", name);
                    continue;
                }
                files.read(name).ifPresent(saved -> decode(saved).forEach((companion, settings) ->
                        PermissionBook.replace(tx, owner.toString(), companion.toString(), settings)));
            }
        };
    }

    /** 一份存档数据 → 同伴 UUID → 设置。 */
    static Map<UUID, Settings> decode(CompoundTag tag) {
        for (String old : OLD_KEYS) {
            if (tag.contains(old)) {
                Constants.LOG.error("[numen-permission] the permission save holds the older rules and modes ('{}'); "
                        + "they are not used and not migrated", old);
                break;
            }
        }
        Map<UUID, Settings> out = new LinkedHashMap<>();
        CompoundTag companions = tag.getCompoundOrEmpty(COMPANIONS);
        for (String key : companions.keySet()) {
            UUID companion;
            try {
                companion = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                Constants.LOG.error("[numen-permission] the permission save has unreadable content: '{}' is not a companion id", key);
                continue;
            }
            out.put(companion, read(companions.getCompoundOrEmpty(key)));
        }
        return out;
    }

    private static Settings read(CompoundTag one) {
        Settings out = Settings.FACTORY;
        CompoundTag tiers = one.getCompoundOrEmpty(TIERS);
        for (String word : tiers.keySet()) {
            Verb verb = Verb.byWord(word);
            Tier tier = Tier.byWord(tiers.getStringOr(word, ""));
            if (verb == null || tier == null) {
                Constants.LOG.error("[numen-permission] the permission save has unreadable content: tier {}={}", word,
                        tiers.getStringOr(word, ""));
                continue;
            }
            out = out.withTier(verb, tier);
        }
        CompoundTag names = one.getCompoundOrEmpty(NAMES);
        for (String word : names.keySet()) {
            Verb verb = Verb.byWord(word);
            if (verb == null) {
                Constants.LOG.error("[numen-permission] the permission save has unreadable content: list of {}", word);
                continue;
            }
            for (Tag name : names.getListOrEmpty(word)) {
                String text = name.asString().orElse("");
                if (!text.isBlank()) {
                    out = out.withName(verb, text);
                }
            }
        }
        return out;
    }
}
