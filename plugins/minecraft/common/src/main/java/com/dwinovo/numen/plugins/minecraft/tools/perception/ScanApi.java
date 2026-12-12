package com.dwinovo.numen.plugins.minecraft.tools.perception;

import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.sdk.NearbyEntities;
import com.dwinovo.numen.plugins.minecraft.tools.ScanOps;
import com.dwinovo.numen.plugins.minecraft.tools.ToolParse;
import com.dwinovo.numen.api.entity.BodyCompat;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.util.Mth;
import com.dwinovo.numen.api.permission.Owners;
import com.dwinovo.numen.api.sdk.BlockAt;
import com.dwinovo.numen.api.sdk.Call;
import com.dwinovo.numen.api.sdk.CellOrEntity;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityInfo;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Flatten;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.ItemInfo;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.Positional;
import com.dwinovo.numen.api.sdk.Rest;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.Seen;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.sdk.Target;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code minecraft.scan}:看她周围——脚下一圈的地形图、某几种方块在哪(一串、最近的一个、一条脉)、附近有哪些种类的方块、附近有谁、
 * 一格方块是什么、一只实体是什么、看不看得见一处。这些函数都在服务端读世界,不动世界,不占身体,什么也不存;脚本拿到的是读到的值(方块、实体都带 Pos,原样能交给下一个函数)。
 * 看分两档:列一片({@code blocks}、{@code entities})只给每样东西本身的事,不问人;细看一样({@code block}、{@code entity})
 * 在本身的事之外,再问登记着的回答者({@link Questions#BLOCK}、{@link Questions#ENTITY}:告示牌的字、里面存着什么、村民的职业、
 * 模组的机器在干什么),各人说的归在各人的名字下,放进 {@code details}。
 */
public final class ScanApi {

    /** 找方块不写半径时搜多远:她"附近"的那一圈,一次搜索与一份结果都不大。 */
    private static final int DEFAULT_SEARCH_RADIUS = 16;
    /** 清点方块种类不写半径时看多远:脚下身边这一圈。 */
    private static final int DEFAULT_TYPES_RADIUS = 8;
    /** 跟一条脉不写半径、不写格数时的界。 */
    private static final int DEFAULT_VEIN_RADIUS = 16;
    private static final int DEFAULT_VEIN_COUNT = 100;
    /** 列实体不写半径时看多远。 */
    private static final int DEFAULT_ENTITY_RADIUS = 24;
    private static final double MIN_ENTITY_RADIUS = 1.0;
    private static final double MAX_ENTITY_RADIUS = 64.0;

    private ScanApi() {}

    public static void install(NumenApi numen) {
        numen.api("scan", "Look around you: the ground map, where blocks are (a list, the nearest, a vein), which kinds "
                + "of block are around, who is near, one block or one entity in full, whether you can see something.",
                ScanApi.class);
    }

    // ---- map ----

    /** 看多大一圈。 */
    public record MapArgs(@Doc("Half-width of the square view in blocks (" + LookAround.MIN_RADIUS + "-"
            + LookAround.MAX_RADIUS + ").") @Omitted("use " + LookAround.DEFAULT_RADIUS) Optional<Integer> radius) {}

    /** 脚下一圈的地形图。 */
    @Doc("A top-down map of the ground around you.")
    public record GroundMap(@Doc("The map, one string per row, north first; cells are separated by spaces.")
                            List<String> rows,
                            @Doc("The cell you stand in: the @.") BlockPos center,
                            String facing,
                            String legend) {}

    @Fn("A top-down map of the ground around you: where you can walk, step, drop, swim.")
    @Example("for _, row in ipairs(minecraft.scan.map().rows) do print(row) end")
    @Example("minecraft.scan.map({radius = 12})")
    @Note("Instant and read-only. @ is you, North is up, East is right, one cell is one block; each cell says how you "
            + "could move onto it and the legend comes with it. To route, trace it cell by cell: . ^ , are walkable; "
            + "# ~ ! v x block or endanger you.")
    @Note("One map instead of many single-block looks; for things further out use `minecraft.scan.blocks` or "
            + "`minecraft.scan.entities`.")
    @SeeAlso({"minecraft.scan.blocks", "minecraft.scan.entities", "minecraft.scan.block"})
    public static GroundMap map(ServerCall call, MapArgs args) {
        return LookAround.render(call.her(), args.radius().orElse(LookAround.DEFAULT_RADIUS));
    }

    // ---- blocks ----

    /** 找哪几种方块。 */
    public record Blocks(@Doc("The block ids or #tags to search for; name every variant.") @Rest List<String> blockIds,
                         @Doc("Spherical search radius in blocks (max " + ScanOps.MAX_RADIUS + ").")
                         @Omitted("search " + DEFAULT_SEARCH_RADIUS + " blocks around you") Optional<Integer> radius,
                         @Doc("How many to return at most: the nearest this many.")
                         @Omitted("every match within the radius") Optional<Integer> count) {}

    @Fn("Find blocks of the given types near you: a list of Blocks, nearest first.")
    @Example("local found = minecraft.scan.blocks(\"iron_ore\", \"deepslate_iron_ore\")\nprint(#found, found[1] and found[1].pos.x)")
    @Example("minecraft.scan.blocks({\"iron_ore\", \"deepslate_iron_ore\"}, {radius = 32, count = 10})")
    @Example("minecraft.scan.blocks(\"#minecraft:beds\")")
    @Note("Read-only; it returns when the search is done. Name every variant you want, or a #tag for a whole family: "
            + "`#minecraft:beds` is every colour of bed.")
    @Note("The result is a plain list of Blocks (name and pos), nearest first, empty when there are none: `#found` is how "
            + "many, `found[1]` the nearest. Without count "
            + "it holds every match within the radius, with count the nearest that many. Hand it on as it is: "
            + "`minecraft.move.walk(found[1])` goes beside the nearest, `minecraft.work.dig(found)` walks up to the "
            + "blocks and digs them, what it digs out dropping on the ground.")
    @Note("Only the nearest one: `minecraft.scan.nearest_block`. The ore vein a block belongs to: "
            + "`minecraft.scan.vein`. Which kinds of block are around at all: `minecraft.scan.block_types`.")
    @Note("Nothing is kept: to use what it found again, keep the result in the program, or scan again.")
    @Note("Only loaded terrain is read: anything further out is UNKNOWN, not empty; an empty result there is not proof "
            + "that none is there — walk that way and scan again. When it could not read all of the radius, the "
            + "program's receipt says which part it missed.")
    @SeeAlso({"minecraft.scan.nearest_block", "minecraft.scan.vein", "minecraft.scan.block_types", "minecraft.work.dig",
            "minecraft.scan.block"})
    public static Pending<List<BlockAt>> blocks(ServerCall call, Blocks args) {
        return ScanOps.blocks(call.her(), args.radius().orElse(DEFAULT_SEARCH_RADIUS),
                ToolParse.parseBlocks(args.blockIds()), args.count().orElse(null));
    }

    // ---- nearest_block ----

    /** 找哪几种方块里最近的一个。 */
    public record Nearest(@Doc("The block ids or #tags to search for; name every variant.") @Rest List<String> blockIds,
                          @Doc("Spherical search radius in blocks (max " + ScanOps.MAX_RADIUS + ").")
                          @Omitted("search " + DEFAULT_SEARCH_RADIUS + " blocks around you") Optional<Integer> radius) {}

    @Fn("The nearest block of the given types, or nil when there is none within the radius.")
    @Example("local bed = minecraft.scan.nearest_block(\"#minecraft:beds\")\nif bed then minecraft.move.walk(bed.pos, 2) end")
    @Example("minecraft.scan.nearest_block(\"iron_ore\", \"deepslate_iron_ore\", {radius = 32})")
    @Note("The same search as `minecraft.scan.blocks`, asking for one: a Block (name and pos) or nil. Read-only; it "
            + "returns when the search is done.")
    @Note("Only loaded terrain is read: nil is not proof that none is there when the program's receipt says part of "
            + "the radius was not read — walk that way and look again.")
    @SeeAlso({"minecraft.scan.blocks", "minecraft.scan.vein", "minecraft.work.dig", "minecraft.move.walk"})
    public static Pending<Optional<BlockAt>> nearestBlock(ServerCall call, Nearest args) {
        return ScanOps.nearest(call.her(), args.radius().orElse(DEFAULT_SEARCH_RADIUS),
                ToolParse.parseBlocks(args.blockIds()));
    }

    // ---- block_types ----

    /** 清点多大一圈。 */
    public record Types(@Doc("Spherical radius in blocks (max " + ScanOps.MAX_RADIUS + ").")
                        @Omitted("look " + DEFAULT_TYPES_RADIUS + " blocks around you") Optional<Integer> radius) {}

    @Fn("Which kinds of block are around you: each with how many and the nearest one, nearest kind first.")
    @Example("for _, t in ipairs(minecraft.scan.block_types()) do print(t.name, t.count) end")
    @Example("local around = minecraft.scan.block_types({radius = 12})\nprint(around[1].name, around[1].nearest.pos.x)")
    @Note("One entry per kind of block (air left out) inside the sphere: {name, count, nearest}, nearest being a Block, "
            + "the one of that kind closest to you. Ordered by how near that block is, so the first is the one under or "
            + "beside you. Read-only; it returns when the count is done.")
    @Note("To look for a kind you know the name of, `minecraft.scan.blocks` or `minecraft.scan.nearest_block` is "
            + "the way; this answers \"what is here\" when you do not know what to ask for.")
    @Note("Only loaded terrain is read: when the program's receipt says part of the radius was not read, kinds out there "
            + "are UNKNOWN, not absent.")
    @SeeAlso({"minecraft.scan.blocks", "minecraft.scan.nearest_block", "minecraft.scan.map", "minecraft.scan.block"})
    public static Pending<List<ScanOps.BlockType>> blockTypes(ServerCall call, Types args) {
        return ScanOps.types(call.her(), args.radius().orElse(DEFAULT_TYPES_RADIUS));
    }

    // ---- vein ----

    /** 哪一条脉。 */
    public record VeinOf(@Doc("A block of the vein: a Block from a scan (its cell must still hold that block), or a Pos "
            + "(whatever is there now).") Target block,
                         @Doc("How far from that block the vein is followed, in blocks (max " + ScanOps.MAX_RADIUS + ").")
                         @Omitted("follow it " + DEFAULT_VEIN_RADIUS + " blocks") Optional<Integer> radius,
                         @Doc("How many blocks to return at most.")
                         @Omitted("up to " + DEFAULT_VEIN_COUNT) Optional<Integer> count) {}

    @Fn("The vein a block belongs to: the blocks of the same kind that touch it and each other, nearest to you first.")
    @Example("local ore = minecraft.scan.nearest_block(\"iron_ore\")\nif ore then minecraft.work.dig(minecraft.scan.vein(ore)) end")
    @Example("minecraft.scan.vein({x = 120, y = 12, z = -35}, {count = 30, radius = 8})")
    @Note("Touching includes diagonals: from the given block it follows every neighbour of the same kind, each one's "
            + "neighbours in turn. The given block itself is in it. A list of Blocks, nearest to you first; empty when "
            + "that cell no longer holds that block, or holds air. Hand it on as it is: `minecraft.work.dig(vein)`.")
    @Note("It stops at count blocks or at radius from the given block; when more of the vein lies beyond, the "
            + "program's receipt says so. It reads loaded terrain only and loads nothing: a vein that runs into "
            + "unloaded ground is reported as unfinished.")
    @SeeAlso({"minecraft.scan.nearest_block", "minecraft.scan.blocks", "minecraft.work.dig"})
    public static Pending<List<BlockAt>> vein(ServerCall call, VeinOf args) {
        return ScanOps.vein(call.her(), args.block().cell(), args.block().block(),
                args.radius().orElse(DEFAULT_VEIN_RADIUS), args.count().orElse(DEFAULT_VEIN_COUNT));
    }

    // ---- entities ----

    /** 哪一类实体。 */
    public enum Kind { HOSTILE, PASSIVE, PLAYER, ITEM, ALL }

    /** 列哪些、看多远。 */
    public record Entities(@Doc("Which entities: hostile = monsters, passive = animals and other mobs, player = "
            + "players, item = items lying on the ground, all = everything.") @Omitted("list all of them")
                           @Positional Optional<Kind> typeFilter,
                           @Doc("Search radius in blocks (1-64).")
                           @Omitted("look " + DEFAULT_ENTITY_RADIUS + " blocks around you") Optional<Double> radius) {}

    /**
     * 半径内的实体由近及远。倒下、正在消失的(死亡动画那二十来刻)不列:它已经打不着、用不了,列出来脚本会对着一具尸体再打一场。
     */
    @Fn("List the entities near you, nearest first, with the ids other functions take.")
    @Example("minecraft.scan.entities(\"hostile\")")
    @Example("minecraft.scan.entities({radius = 12})")
    @Example("minecraft.scan.entities(\"item\", {radius = 8})")
    @Note("Picking up what lies around is walking to each: `for _, item in ipairs(minecraft.scan.entities(\"item\", "
            + "{radius = 8})) do pcall(minecraft.move.walk, item) end`. The pcall is for an item that is gone by the time "
            + "you turn to it, taken on the way to another or merged into the pile beside it: a walk to it fails with "
            + "not_found.")
    @Note("Instant and read-only. All of them, nearest first: each is an Entity (id, type, category, pos, distance, "
            + "hp); a dropped item is an Item (also item, count and pickup_delay, ticks before anyone can pick it up); "
            + "one that is somebody's (a tamed animal, a fishing bobber on its line) has owner: you, your owner, or "
            + "the other player's id (name). One entity in full: minecraft.scan.entity.")
    @Note("Hand one on as it is: `local e = minecraft.scan.entities(\"hostile\")[1]; minecraft.fight.attack(e)`, and the same "
            + "with minecraft.use.entity(e) or minecraft.move.walk(e.pos). An id is kind@code, like zombie@3f9a1c "
            + "(player@ab12cd for a player, with its name in name): the code is the start of the entity's UUID, so it is the same "
            + "after a restart.")
    @SeeAlso({"minecraft.scan.entity", "minecraft.scan.map", "minecraft.fight.attack", "minecraft.use.entity"})
    public static List<Seen> entities(ServerCall call, Entities args) {
        NumenPlayer self = call.her();
        double radius = Mth.clamp(args.radius().orElse((double) DEFAULT_ENTITY_RADIUS), MIN_ENTITY_RADIUS,
                MAX_ENTITY_RADIUS);
        Kind filter = args.typeFilter().orElse(Kind.ALL);
        List<Entity> raw = NearbyEntities.within(self, radius, Entity.class, Entity::isAlive);
        raw = new ArrayList<>(raw);
        raw.sort(Comparator.comparingDouble(self::distanceTo));
        List<Seen> out = new ArrayList<>();
        for (Entity e : raw) {
            if (filter != Kind.ALL && filter != kindOf(e)) {
                continue;
            }
            out.add(row(e, basics(self, e)));
        }
        return out;
    }

    /** 一只实体本身的事:编号、种类、位置、名字,加上哪一类、离她多远、血量、是谁的。列一片与细看一只说的是这同一份。 */
    private static EntityInfo basics(NumenPlayer self, Entity e) {
        Optional<Double> hp = e instanceof LivingEntity le ? Optional.of((double) le.getHealth()) : Optional.empty();
        Optional<Double> maxHp = e instanceof LivingEntity le ? Optional.of((double) le.getMaxHealth())
                : Optional.empty();
        return EntityInfo.of(e).seen(Optional.of(kindOf(e).name().toLowerCase(java.util.Locale.ROOT)),
                Optional.of(Math.round(self.distanceTo(e) * 10.0) / 10.0), hp, maxHp,
                Optional.ofNullable(Owners.toldTo(self, e)));
    }

    /** 交给脚本的那一行:掉落物在实体的那些字段之外带上它是什么、几个、多久之后能捡,别的就是 {@code info}。 */
    private static Seen row(Entity e, EntityInfo info) {
        return e instanceof ItemEntity item ? item(item, info) : info;
    }

    /** 地上的一件掉落物此刻的那一行,和 {@code minecraft.scan.entities} 列它时是同一份:别的函数交回掉落物时用它。 */
    public static ItemInfo item(NumenPlayer self, ItemEntity item) {
        return item(item, basics(self, item));
    }

    private static ItemInfo item(ItemEntity item, EntityInfo info) {
        ItemStack stack = item.getItem();
        // 刚掉下来的东西原版要过一小段冷却才让人捡:还剩几刻写在行里,走到跟前没捡起来时看得出是不是还在冷却
        return new ItemInfo(info, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(),
                com.dwinovo.numen.plugins.minecraft.platform.NumenServices.VANILLA.pickupDelay(item));
    }

    private static Kind kindOf(Entity e) {
        if (e instanceof Player) {
            return Kind.PLAYER;
        }
        if (e instanceof Monster) {
            return Kind.HOSTILE;
        }
        return e instanceof ItemEntity ? Kind.ITEM : Kind.PASSIVE;
    }

    // ---- entity ----

    /** 哪一只。 */
    public record Who(@Doc("The entity: an Entity from minecraft.scan.entities, or its id (zombie@3f9a1c).")
                      EntityRef entity) {}

    @Fn("One entity in full: what minecraft.scan.entities lists for it, and what else is known about it (a villager's "
            + "profession, whether an animal is tamed, what it holds and wears).")
    @Example("local v = minecraft.scan.entity(\"villager@3f9a1c\").details.villager\nif v then print(v.profession, v.level) "
            + "end")
    @Example("local tame = minecraft.scan.entity(\"wolf@3f9a1c\").details.tame\nprint(tame and tame.sitting)")
    @Note("Instant and read-only, for an entity that is loaded in your dimension. The same Entity (or Item) "
            + "minecraft.scan.entities lists, with details filled in.")
    @Note("details is a table with one named entry per kind of fact; an entry is there only when it applies. villager "
            + "= {profession, level}: the profession id (minecraft:none without a job) and the trade level 1-5. tame "
            + "= {tamed, sitting, saddled}: sitting on animals that can be told to sit, saddled on a mount that wears "
            + "a saddle or can be given one now. equipment = what it holds and wears, a {item, count} under each of "
            + "mainhand, offhand, head, chest, legs, feet that is not empty. fishing, on a fishing bobber = {in_water, "
            + "bite, hooked}: whether it lies in water, whether a fish is biting right now (reeling in catches it "
            + "only then), and the id of an entity it is stuck in instead. A mod's integration adds entries of its own for its entities.")
    @SeeAlso({"minecraft.scan.entities", "minecraft.scan.block", "minecraft.time.watch"})
    public static Seen entity(ServerCall call, Who args) {
        return full(call.her(), call.entity(args.entity()));
    }

    /** 一只实体完整的样子:列一片时说的那一行,加上关于它还知道的事。细看一只、盯着一只等它变,交回的都是这同一份。 */
    public static Seen full(NumenPlayer self, Entity e) {
        return row(e, basics(self, e).detailed(Descriptions.of(Questions.ENTITY, self, e)));
    }

    // ---- block ----

    /** 哪一格。 */
    public record Cell(@Doc("The block's cell.") BlockPos cell) {}

    /** 一格方块的详情:前面是方块本身的事,{@code details} 是回答者们说的,回答者的名字到它说的字段。 */
    @Doc("One block in full: what it is, what digging it takes and what else is known about it.")
    public record BlockInfo(@Flatten BlockAt block,
                            @Doc("Its state, facing = \"north\" ...") Optional<Map<String, String>> properties,
                            boolean isAir,
                            boolean isSolid,
                            boolean isLiquid,
                            double hardness,
                            boolean unbreakable,
                            boolean needsCorrectTool,
                            boolean currentHandCorrectTool,
                            double distance,
                            boolean inReach,
                            @Doc("What else is known about it, one named entry per kind of fact: sign, storage, "
                                    + "furnace, and the entries a mod's integration adds for its own blocks. Empty "
                                    + "when nothing more is known.")
                            Map<String, Map<String, Object>> details) {}

    @Fn("One block: its id and state, hardness, whether your held tool is right, whether it is in reach, "
            + "and what else is known about it (a sign's text, what it holds).")
    @Example("minecraft.scan.block({x = 120, y = 64, z = -35})")
    @Example("local held = minecraft.scan.block({x = 120, y = 64, z = -35}).details.storage\nif held and held.inventories "
            + "then for _, it in ipairs(held.inventories[1].items) do print(it.item, it.count) end end")
    @Example("local f = minecraft.scan.block({x = 120, y = 64, z = -35}).details.furnace\nprint(f and f.cook_percent)")
    @Note("Instant and read-only, from any distance; nothing is opened or moved. The block id and its state properties "
            + "(an end_portal_frame's has_eye), hardness, whether the tool in hand is right, and "
            + "whether it is within your reach.")
    @Note("details is a table with one named entry per kind of fact; an entry is there only when it applies, and a "
            + "mod's integration adds entries of its own for its blocks. sign = {front, back, waxed}: the four lines "
            + "of each side, and whether it is waxed (its text can no longer be edited).")
    @Note("details.storage is what the block holds, on a block that exposes its storage the way chests and "
            + "furnaces do: inventories, fluids and energy, each only when the block has it. An inventory is {sides, "
            + "slots, items}: the faces it is reached from (all = no particular face), how many slots it has, and "
            + "one {slot, item, count} per slot that is not empty (slot counts from 0 within that inventory). A "
            + "block that shows different slots on different faces (a furnace) has several inventories, and the same "
            + "items can be in more than one of them. A fluid storage is {sides, tanks}, each tank {fluid, "
            + "amount_mb, capacity_mb} with no fluid while it is empty. energy = {stored_fe, capacity_fe, accepts, "
            + "provides}.")
    @Note("details.furnace, on a furnace, blast furnace or smoker that is working: fuel_seconds, how long the fuel "
            + "being burned lasts (only while it burns); cook_percent, how far the item being cooked is (only while "
            + "one is cooking); cook_seconds_left (only while it cooks and fuel burns: without fire the progress "
            + "goes back down).")
    @Note("What a block holds and how full it is are read here. Putting in and taking out are the block's own group "
            + "of functions: minecraft.container for a chest or a barrel, minecraft.furnace, minecraft.brewing and the others.")
    @SeeAlso({"minecraft.scan.blocks", "minecraft.scan.entity", "minecraft.scan.sight"})
    @SuppressWarnings("deprecation")  // BlockBehaviour.isSolid() 带的是 Mojang 的"别覆写"标记,不是要淘汰
    public static BlockInfo block(ServerCall call, Cell args) {
        NumenPlayer self = call.her();
        BlockPos pos = args.cell();
        BlockState state = self.level().getBlockState(pos);
        // 方块状态(末地门框的 has_eye/facing、楼梯朝向……):没有就不出这一项
        Optional<Map<String, String>> properties = Optional.empty();
        if (!state.getProperties().isEmpty()) {
            Map<String, String> props = new LinkedHashMap<>();
            for (Property<?> p : state.getProperties()) {
                props.put(p.getName(), propValue(state, p));
            }
            properties = Optional.of(props);
        }
        float hardness = state.getDestroySpeed(self.level(), pos);
        boolean needsTool = state.requiresCorrectToolForDrops();
        ItemStack hand = self.getMainHandItem();
        boolean handIsRightTool = hand.isCorrectToolForDrops(state);
        double distance = Math.sqrt(self.distanceToSqr(Vec3.atCenterOf(pos)));
        return new BlockInfo(BlockAt.of(pos, state), properties, state.isAir(), state.isSolid(),
                !state.getFluidState().isEmpty(), hardness, hardness < 0, needsTool, handIsRightTool,
                Math.round(distance * 10.0) / 10.0, BodyCompat.canReachBlock(self, pos, 0.0),
                Descriptions.of(Questions.BLOCK, self, pos));
    }

    /** 一个方块状态属性写成的值("true"、"north")。 */
    private static <T extends Comparable<T>> String propValue(BlockState state, Property<T> p) {
        return p.getName(state.getValue(p));
    }

    // ---- sight ----

    /** 看哪儿。 */
    public record Look(@Doc("What to look at: a cell (a Pos, a Block) or an entity.") CellOrEntity target) {}

    /** 看不看得见。 */
    public record Sight(@Doc("A line from your eyes reaches it.") boolean visible,
                        @Doc("Blocks from your eyes.") double distance,
                        @Doc("When you cannot see it: the first block in the way, one to dig out before grass and the "
                                + "like.") Optional<BlockAt> blockedBy) {}

    /**
     * 她看不看得见:一格是从她的眼睛朝那一格冲着她的各面打视线({@link com.dwinovo.numen.api.entity.Sight},看不看得见一格只在那里判),
     * 有一面碰上它、路上没隔着东西就看得见;空着的一格(没有轮廓)是视线到它中心不隔东西;一只实体照原版的视线判(看它的眼睛)。看不见时说
     * 挡着的第一格:先说要挖开的硬遮挡,只隔着草这类软遮挡时是那一格。
     */
    @Fn("Whether you can see a cell or an entity from where you stand, and what is in the way when you cannot.")
    @Example("local s = minecraft.scan.sight({x = 120, y = 64, z = -35})\nprint(s.visible, s.blocked_by)")
    @Example("minecraft.scan.sight(\"zombie@3f9a1c\")")
    @Note("Instant and read-only. A cell is seen when a line from your eyes reaches one of its faces turned to you (an "
            + "empty cell: its middle) with nothing in between; an entity, when you see its eyes.")
    @Note("Sight is not needed to click or dig: minecraft.use and minecraft.work.dig only need the target within reach.")
    @SeeAlso({"minecraft.scan.block", "minecraft.scan.entities"})
    public static Sight sight(ServerCall call, Look args) {
        NumenPlayer her = call.her();
        ServerLevel level = her.serverLevel();
        Vec3 eye = her.getEyePosition();
        CellOrEntity target = args.target();
        boolean visible;
        com.dwinovo.numen.api.entity.Sight.Trace seen;
        Vec3 to;
        if (target.entity() != null) {
            Entity entity = target.entity().in(level);
            if (entity == null) {
                throw new ApiError(ErrorKind.NOT_FOUND, target.entity() + " is not near you", Call.of("minecraft.scan.entities"));
            }
            to = entity.getEyePosition();
            visible = her.hasLineOfSight(entity);
            seen = com.dwinovo.numen.api.entity.Sight.trace(level, eye, to, null);
        } else {
            BlockPos cell = target.cell();
            boolean solid = com.dwinovo.numen.api.entity.Sight.clickable(level, cell);
            to = Vec3.atCenterOf(cell);
            seen = null;
            visible = false;
            for (Vec3 point : solid ? com.dwinovo.numen.api.entity.Sight.faces(level, eye, cell) : List.of(to)) {
                com.dwinovo.numen.api.entity.Sight.Trace trace =
                        com.dwinovo.numen.api.entity.Sight.trace(level, eye, point, cell);
                boolean clear = solid ? trace.clear() : trace.hard().isEmpty() && trace.soft().isEmpty();
                if (clear || seen == null || trace.hard().size() < seen.hard().size()) {
                    seen = trace;
                    visible = clear;
                }
                if (clear) {
                    break;
                }
            }
        }
        BlockPos blocker = visible || seen == null ? null : !seen.hard().isEmpty() ? seen.hard().get(0)
                : seen.soft().isEmpty() ? null : seen.soft().get(0);
        return new Sight(visible, Math.round(eye.distanceTo(to) * 10.0) / 10.0,
                blocker == null ? Optional.empty() : Optional.of(BlockAt.of(blocker, level.getBlockState(blocker))));
    }
}
