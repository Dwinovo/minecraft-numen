package com.dwinovo.numen.plugins.minecraft.tools.perception;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityInfo;
import com.dwinovo.numen.api.sdk.Flatten;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.ServerCall;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * {@code minecraft.status}:她此刻的身体、主人、世界。三个函数都在服务端当场读、当场回,不占身体、不动世界;位置是 Pos,原样就能交给要一格的
 * 参数({@code minecraft.move.walk(minecraft.status.owner().pos)})。
 */
public final class StatusApi {

    private StatusApi() {}

    public static void install(NumenApi numen) {
        numen.api("status", "Your body, your owner and the world right now.", StatusApi.class);
    }

    @Fn("Your body: health, hunger, position, the way you face, biome, what is in your hands and on you, movement state.")
    @Example("local me = minecraft.status.self()\nprint(me.pos.x, me.pos.y, me.pos.z, me.hp)")
    @Note("Instant and read-only. You are an entity like any other: id, type, name and pos, and the same fields "
            + "minecraft.scan.entity gives for one (health, hunger, effects, water and breath, riding, hands and what you "
            + "wear, movement state, the way you face, dimension, biome, the structures you stand in, experience, "
            + "attributes, respawn point, game mode, backpack slots). The Entity class lists them all. "
            + "The ones that matter every turn (health, hunger, effects, water and breath, riding, what is in your hands "
            + "and on you, and mod additions marked that way) are also in front of you every turn, in <state>, "
            + "under the same names; a field with nothing to tell is not there.")
    @Note("It does not list your backpack: what you carry is in front of you every turn, and minecraft.inv.items reads "
            + "it kind by kind.")
    @SeeAlso({"minecraft.status.owner", "minecraft.status.world"})
    public static EntityInfo self(ServerCall call) {
        // 背包不在这里。它是「状态」不是「事件」——值会沉进对话历史,而历史里的状态永远不会过期:十轮之后她读到那份快照,
        // 和这一轮挂在请求里的实时背包对不上。全量背包只有一个来源(runtime_state 的 <inventory>)。
        NumenPlayer self = call.her();
        return EntityInfo.of(self).answered(Descriptions.of(Questions.ENTITY, self, self));
    }

    /** 她的主人。 */
    @Doc("Your owner right now — with several owners, the one who last spoke to you and is in the game, else the one "
            + "who created you; an Entity (a player) with what is known about them. When they are offline, only online "
            + "(false) is there.")
    public record Owner(@Flatten Optional<EntityInfo> entity,
                        @Doc("They are in the game.") boolean online,
                        @Doc("They are in your dimension (then distance is there).") Optional<Boolean> sameDimension) {}

    @Fn("Your owner: online or not, and as an entity: health, hunger, position, distance from you, held items.")
    @Example("local owner = minecraft.status.owner()\nif owner.online then print(owner.pos.x, owner.pos.z) end")
    @Note("Instant and read-only. An offline owner comes back as online:false. An online one has the fields "
            + "minecraft.scan.entity gives for a player, and distance only while you are in the same dimension.")
    @SeeAlso("minecraft.status.self")
    public static Owner owner(ServerCall call) {
        NumenPlayer self = call.her();
        // 全服去找:原版 getOwner() 只在宠物所在的那一层世界里找,别的维度的主人会被当成不在线
        Player player = self.resolveOwnerPlayer();
        if (player == null) {
            return new Owner(Optional.empty(), false, Optional.empty());
        }
        return new Owner(Optional.of((EntityInfo) ScanApi.full(self, player)), true,
                Optional.of(self.level().dimension().equals(player.level().dimension())));
    }

    /** 天气。 */
    public enum Weather { CLEAR, RAIN, THUNDER }

    /** 世界。 */
    public record World(String dimension, long gameTime, boolean isBrightOutside, boolean isDarkOutside,
                        Weather weather) {}

    @Fn("The world: dimension, game time, whether it is bright or dark outside, weather.")
    @Example("minecraft.status.world()")
    @Note("Instant and read-only. Darkness and weather matter for mobs, combat and sailing.")
    @SeeAlso("minecraft.status.self")
    public static World world(ServerCall call) {
        Level level = call.her().level();
        Weather weather = level.isThundering() ? Weather.THUNDER : level.isRaining() ? Weather.RAIN : Weather.CLEAR;
        return new World(level.dimension().identifier().toString(), level.getLevelData().getGameTime(),
                level.isBrightOutside(), level.isDarkOutside(), weather);
    }
}
