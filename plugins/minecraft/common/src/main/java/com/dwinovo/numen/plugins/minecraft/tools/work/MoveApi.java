package com.dwinovo.numen.plugins.minecraft.tools.work;

import net.minecraft.util.Mth;
import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.plugins.minecraft.nav.Walked;
import com.dwinovo.numen.plugins.minecraft.pathing.api.Travel;
import com.dwinovo.numen.plugins.minecraft.task.move.Arrival;
import com.dwinovo.numen.plugins.minecraft.task.move.FollowTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.move.MoveToTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.move.Where;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.Positional;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.ServerCall;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import java.util.Comparator;
import java.util.Optional;

/**
 * {@code minecraft.move}:移动——走到一处({@code walk})、用创造飞行飞到一处({@code fly})、用鞘翅滑翔到一列附近({@code glide})、离开某物({@code away})、
 * 跟着谁走一阵({@code follow})。走只走(默认可挖可搭,不改地形走得到就不改),从不飞,{@code away}、{@code follow} 同样;{@code fly} 只用创造飞行,{@code glide} 只用鞘翅。
 * 用哪种由调用方说,寻路不比价钱;能不能动哪一格由权限层在动手那一刻决定,不在这里判。模型只说去哪、多近算到,怎么走(怎么飞)归寻路。
 */
public final class MoveApi {

    /** follow 默认跟到几米内。3 米大致是"就在旁边"又不至于挤到主人身上。 */
    private static final int DEFAULT_DISTANCE = 3;
    private static final int MIN_DISTANCE = 2;
    private static final int MAX_DISTANCE = 16;
    /** follow 默认跟多久:一分钟,够走一段路,又不至于让程序一直等着。 */
    private static final int DEFAULT_FOLLOW_SECONDS = 60;
    /** follow 至多跟多久:一个游戏日。 */
    private static final int MAX_FOLLOW_SECONDS = 20 * 60;

    private MoveApi() {}

    public static void install(NumenApi numen) {
        numen.codec(Where.class, Where.CODEC);
        numen.api("move", "Moving, one verb for each way of going. `walk` goes to a place on foot: walking and swimming, digging and "
                + "building only where it finds no way on foot. `fly` goes to a place with creative flight, when you may fly, and "
                + "hovers there. `glide` crosses a long way on the elytra you wear and lands near a column. `away` and `follow` "
                + "go on foot. A trip ends with the account of how it went.",
                MoveApi.class);
    }

    /** 去哪儿、多近算到:走与飞同一份。 */
    public record Walk(@Doc("Where: a Pos, a Block, an Entity (where it is now), a list of Blocks or Cells from a scan (any of "
            + "its cells), a column {x = …, z = …} or a height {y = …}.") Where where,
                       @Doc("How close counts as there, in blocks (1-" + Arrival.MAX_RANGE + ").")
                       @Omitted("stand in it; a Block, an Entity or a list of Blocks you can't stand in, go beside (within "
                               + Arrival.BESIDE + " blocks)") @Positional Optional<Integer> distance) {}

    @Fn("Go to a place on foot: walk and swim, dig and build where it finds no way on foot. It never flies.")
    @Example("minecraft.move.walk({x = 120, y = 64, z = -35})")
    @Example("minecraft.move.walk(minecraft.scan.nearest_block(\"iron_ore\"))")
    @Example("minecraft.move.walk(creeper, 6)")
    @Example("minecraft.move.walk({x = 120, z = -35})")
    @Example("minecraft.move.walk({y = 12})")
    @Note("Use it for ordinary trips over ground you can reach. `minecraft.move.fly` (when you may fly) crosses what can't be "
            + "walked; `minecraft.move.glide` crosses long open distances on an elytra.")
    @Note("Background work with an end: it returns when you are there or can't get further, and says how it went: where you "
            + "stand, how far you still were from where you were heading, how many blocks it broke and placed, what your "
            + "owner and the rules ruled about the cells it wanted to change. A trip that stops short fails with its "
            + "reason and the same account in the error's data.")
    @Note("Without a distance a Pos, a column or a height is stood in (a Pos inside rock is dug into); a Block, an Entity "
            + "or a list of Blocks is gone beside. With a distance, within that many blocks of it.")
    @Note("It takes a way on foot when it finds one and digs, bridges or pillars only when it finds none; a way round too "
            + "long to turn up in a short search counts as none. Which blocks it may "
            + "change is your owner's rules to say: cells they forbid are walls to it, cells they ask about cost extra and "
            + "your owner is asked when the trip gets to one. A cell your owner refuses is a wall for the rest of this "
            + "trip: it plans around it, and fails with kind denied when there is no way around. It never digs the block "
            + "under its feet or gravel overhead, never lets liquid in, and takes a drop only as high as your health "
            + "allows.")
    @Note("Walking to a dropped item (an Item of `minecraft.scan.entities(\"item\")`, or its id) ends where you pick it up: "
            + "it goes into your inventory as you get there, once its pickup_delay has run out and when you have room "
            + "for it.")
    @Note("With creative flight on it still walks: if you are flying when it starts it first comes down to the ground "
            + "(the account says so) and goes on from there.")
    @Note("Sitting in a boat, it sails to the water nearest the place; a place on land ends at the shore, still sitting "
            + "in the boat. Any other vehicle, or a place that is not a Pos or a column, fails at once and names "
            + "`minecraft.use.dismount()`: a trip never steps off by itself. Walking sails a boat over water; any other walk "
            + "needs you to step off first. While you ride something, `riding` in <state> names it.")
    @Note("A Pos, Block or list of Blocks that can't be stood in, used or reached as asked, or an Entity that is gone, fails "
            + "at once with the reason and nothing starts.")
    @SeeAlso({"minecraft.move.fly", "minecraft.move.glide", "minecraft.move.away", "minecraft.move.follow", "minecraft.use.dismount", "numen.task.stop"})
    public static Job<Walked> walk(ServerCall call, Walk args) {
        return Job.of(new MoveToTaskRecord(call, Arrival.to(args.where(), args.distance().orElse(null)), Travel.WALK));
    }

    @Fn("Fly to a place with creative flight and hover there. Only when you may fly (creative); it never uses an elytra.")
    @Example("minecraft.move.fly({x = 120, y = 64, z = -35})")
    @Example("minecraft.move.fly(minecraft.scan.nearest_block(\"iron_ore\"), 4)")
    @Note("The same place and distance as `minecraft.move.walk`, and it may be at a height in mid-air. Use it to cross gaps, "
            + "lava, water and mountains when you may fly; a place close by over open ground is `minecraft.move.walk`.")
    @Note("Background work with an end, with the same account as `minecraft.move.walk`, plus how far you flew and where you "
            + "took off and landed. A trip that stops short fails with its reason and the same account in the error's data.")
    @Note("It flies there and lands, or hovers when the place is a Pos in mid-air. It stays on the ground when going on "
            + "foot costs less, and flies where walking can't go.")
    @Note("When you may not fly, the call is refused at once, and says so: `minecraft.move.walk` goes on foot, and "
            + "`minecraft.move.glide` crosses a long way if you wear an elytra.")
    @Note("Sitting in a boat or on a mount, it fails at once and names `minecraft.use.dismount()`.")
    @SeeAlso({"minecraft.move.walk", "minecraft.move.glide", "minecraft.use.dismount", "numen.task.stop"})
    public static Job<Walked> fly(ServerCall call, Walk args) {
        return Job.of(new MoveToTaskRecord(call, Arrival.to(args.where(), args.distance().orElse(null)), Travel.FLY));
    }

    /** 滑翔去哪:一列。 */
    public record Glide(@Doc("Where to glide to: a column {x = …, z = …}. A Pos, a Block or an Entity is taken as the column "
            + "it is in (an Entity: the column it stands in now); its y is ignored, because the height you land at is "
            + "the ground's. A height {y = …} alone has no column and is refused.") Where where) {}

    @Fn("Cross a long way by gliding on the elytra you wear, and land near a column. It never uses creative flight.")
    @Example("minecraft.move.glide({x = 400, z = -200})")
    @Example("minecraft.move.glide(minecraft.scan.entities()[1])")
    @Note("Use it for long open distances (a hundred blocks or more); within 16 blocks of the column it is refused, and "
            + "`minecraft.move.walk` goes there.")
    @Note("It walks to a spot nearby with open sky, takes off, climbs on firework rockets from your pack or offhand to a "
            + "height above the terrain on the way, glides toward the column, and starts coming down when it is within 16 "
            + "blocks of it. It lands on the nearest safe ground, not on the exact spot: natural solid ground with open "
            + "sky above, not at a ledge's edge, not in liquid. The ground decides which level you land on and how far "
            + "from the column, and the trip ends at touchdown: it does not walk the rest.")
    @Note("Background work with an end, with the same account as `minecraft.move.walk`, plus the cell you landed on, how far "
            + "that is from the column (horizontally), the rockets used and the elytra's wear. `minecraft.move.walk` goes the rest.")
    @Note("It needs an unbroken elytra worn (`minecraft.gear.wear`), at least 5 firework rockets in your pack or offhand (with "
            + "fewer it can still step off a ledge nearby and glide down, using none) and at least 5 durability left on "
            + "the elytra. When one of these is missing, or there is no open spot to take off, no way past the terrain, or "
            + "no safe ground to land on near the column, the call is refused at once and says what is missing and what to do.")
    @Note("If it has to come down early, before it is within 16 blocks of the column (the rockets or the elytra's "
            + "durability fall below 5, or something blocks the way), it takes off again from where it landed when the "
            + "column is still more than 96 blocks away and rockets and durability allow; otherwise the call ends there "
            + "and fails with the reason and how far from the column you are. It does not turn into a walk.")
    @Note("It glides in creative mode too. Sitting in a boat or on a mount, it fails at once and names `minecraft.use.dismount()`.")
    @SeeAlso({"minecraft.move.walk", "minecraft.move.fly", "minecraft.gear.wear", "minecraft.use.glide", "minecraft.use.dismount", "numen.task.stop"})
    public static Job<Walked> glide(ServerCall call, Glide args) {
        return Job.of(new MoveToTaskRecord(call, Arrival.to(column(call, args.where()), null), Travel.GLIDE));
    }

    /** 滑翔去的那一列:一列就是它;格、方块、实体取它所在的那一列;一堆格子取离她最近的那一格所在的列;只有高度没有列,拒绝。 */
    private static Where.Column column(ServerCall call, Where where) {
        if (where instanceof Where.Column column) {
            return column;
        } else if (where instanceof Where.Cell cell) {
            return new Where.Column(cell.pos().getX(), cell.pos().getZ());
        } else if (where instanceof Where.Mob mob) {
            Entity entity = call.entity(mob.ref());
            return new Where.Column(entity.getBlockX(), entity.getBlockZ());
        } else if (where instanceof Where.Cells cells) {
            BlockPos nearest = cells.cells().stream()
                    .min(Comparator.comparingDouble(cell -> cell.distSqr(call.her().blockPosition()))).orElseThrow();
            return new Where.Column(nearest.getX(), nearest.getZ());
        } else {
            Where.Height height = (Where.Height) where;
            throw new IllegalArgumentException("gliding goes to a column: a height {y = …} alone has "
                    + "no x and z; give a column {x = …, z = …}, a Pos, a Block or an Entity");
        }
    }

    /** 离开什么、多远。 */
    public record Away(@Doc("What to get away from: a Pos, a Block, an Entity (where it is now), a list of Blocks or Cells.")
                       Where from,
                       @Doc("How far to get, in blocks (1-" + Arrival.MAX_RANGE + ").") int distance) {}

    @Fn("Get at least a distance away from something, on foot.")
    @Example("minecraft.move.away(creeper, 12)")
    @Example("minecraft.move.away({x = 120, y = 64, z = -35}, 8)")
    @Note("The same trip as `minecraft.move.walk`, on foot, with the same account when it ends: it is done once you are that far from "
            + "every cell of it, and ends there.")
    @Note("Sitting in a boat or on a mount, it fails at once and names `minecraft.use.dismount()`.")
    @SeeAlso({"minecraft.move.walk", "numen.task.stop"})
    public static Job<Walked> away(ServerCall call, Away args) {
        return Job.of(new MoveToTaskRecord(call, Arrival.away(args.from(), args.distance()), Travel.WALK));
    }

    /** 跟谁、多近、多久。 */
    public record Follow(@Doc("Who to follow: an Entity from minecraft.scan.entities, or its id (zombie@3f9a1c).")
                         @Omitted("follow your owner") @Positional Optional<EntityRef> entity,
                         @Doc("How close to stay, in blocks (" + MIN_DISTANCE + "-" + MAX_DISTANCE + ").")
                         @Omitted("stay within " + DEFAULT_DISTANCE) Optional<Integer> distance,
                         @Doc("Follow for this many seconds of world time (up to " + MAX_FOLLOW_SECONDS + "), then "
                                 + "stop and return.") @Omitted("follow for " + DEFAULT_FOLLOW_SECONDS + " s")
                         Optional<Integer> seconds) {}

    /**
     * 跟着走:不点名就是跟主人,点名了就跟那一只——两者目标消失时的含义不同,见 {@code FollowTaskRecord#target}。点名的那只按 UUID 认:
     * 记录里存它,受理这一刻先认到它,认不到当场失败。总有期限:不给秒数就跟一分钟。
     */
    @Fn("Tag along with your owner, or with an entity you name, on foot for a while.")
    @Example("minecraft.move.follow()")
    @Example("minecraft.move.follow(\"player@ab12cd\", {distance = 5, seconds = 30})")
    @Note("Background work with an end: it returns after seconds (default " + DEFAULT_FOLLOW_SECONDS + "), or when "
            + "your owner stops it, with the same account of the trip as `minecraft.move.walk`. You go quiet while already "
            + "beside them.")
    @Note("Following a named entity ends if it dies or leaves the loaded area; following your owner just waits while "
            + "they are offline. When they are already out of reach as you call it, the call is refused with the "
            + "reason and nothing starts.")
    @Note("It travels the way `minecraft.move.walk` does, on foot: it digs, bridges or pillars to keep up only when it finds "
            + "no way on foot, within what your owner's rules allow, and says so in the account.")
    @SeeAlso({"minecraft.scan.entities", "minecraft.move.walk", "numen.task.stop"})
    public static Job<Walked> follow(ServerCall call, Follow args) {
        int distance = Mth.clamp(args.distance().orElse(DEFAULT_DISTANCE), MIN_DISTANCE, MAX_DISTANCE);
        long ticks = Mth.clamp(args.seconds().orElse(DEFAULT_FOLLOW_SECONDS), 1, MAX_FOLLOW_SECONDS) * 20L;
        if (args.entity().isEmpty()) {
            return Job.of(new FollowTaskRecord(call, distance, null, null, ticks));
        }
        Entity target = call.entity(args.entity().get());
        return Job.of(new FollowTaskRecord(call, distance, target.getUUID(), target.getName().getString(), ticks));
    }
}
