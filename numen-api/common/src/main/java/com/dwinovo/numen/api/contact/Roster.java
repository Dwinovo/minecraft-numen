package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.social.Directory;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Reason;
import com.dwinovo.numen.api.social.Refusal;

import java.util.Map;
import java.util.UUID;

/**
 * 名册在某一刻的快照:每只同伴的主人,和渲染要用的名字(玩家的、同伴的)。名册本身是服务端主线程上的数据,而 {@code social} 在数据库的车道上跑,
 * 所以每个入口都在主线程上取一份快照、交给事务;车道上从不碰名册。快照不可变。
 *
 * <p>{@code social} 里一方的编号就是玩家或同伴的 UUID 的文本;名字查不到的一方(没上过线又不是任何同伴的主人的人)只显示身份。
 *
 * @param owners 同伴 → 她的主人
 * @param names  玩家与同伴 → 给人读的名字;没有名字的不在表里
 */
public record Roster(Map<UUID, UUID> owners, Map<UUID, String> names) implements Directory {

    public Roster {
        owners = Map.copyOf(owners);
        names = Map.copyOf(names);
    }

    @Override
    public String ownerOf(String companion) {
        UUID owner = owners.get(UUID.fromString(companion));
        if (owner == null) {
            throw new Refusal(Reason.UNKNOWN_COMPANION, "no companion '" + companion + "'");
        }
        return owner.toString();
    }

    /** 这一方给人读的名字;不知道是空串。 */
    public String name(Party party) {
        return names.getOrDefault(UUID.fromString(party.id()), "");
    }

    /** 写给模型的身份,名字只是附带({@link EntityLabel#shown(UUID, String)}):人与同伴同一种,同伴也是玩家。 */
    public String shown(Party party) {
        return EntityLabel.shown(UUID.fromString(party.id()), name(party));
    }

    /** 点名一方用的身份,不带名字:{@code player@短码}。 */
    public static String id(Party party) {
        return EntityLabel.shown(UUID.fromString(party.id()), null);
    }

    /** 群的身份:{@code group@} 加聊天编号的短码。聊天编号是 UUID 的文本,由 {@link Contacts} 建聊天时保证。 */
    public static String groupId(String chat) {
        return "group@" + EntityLabel.code(UUID.fromString(chat));
    }
}
