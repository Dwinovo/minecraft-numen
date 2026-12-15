package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gear.GearSlot;
import com.dwinovo.numen.api.sdk.Countdown;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.WorkProfile;
import com.dwinovo.numen.plugins.minecraft.pathing.api.Snapshots;
import com.dwinovo.numen.plugins.minecraft.task.chain.HostileResponse;
import com.dwinovo.numen.plugins.minecraft.platform.NumenServices;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerDataHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 原版里"这只实体怎么样"的回答者,每个说它负责的那几个字段:生命、饥饿、效果、水与氧气、骑乘、手上与身上、敌对生物逼近时身体怎么办(这几个每一轮都给她看,没有可说的字段就不出现),
 * 移动、朝向与所在、经验、属性、重生点、游戏模式与背包格、村民的职业、驯没驯服、浮漂。她自己、主人、村民问的是同一道题
 * ({@link Questions#ENTITY}),字段摊在结果里和指认用的几项(id、type、pos、name、category、distance、owner)同一层。
 * 经插件的门登记({@link #install}),和模组的回答者同一个写法;多认一样就是在这里多写一个、列进 {@link #install}。
 * 一个字段只有一个主人:浮漂是不是在水里就是实体通用的 {@code in_water}。
 */
public final class EntityDescribers {

    private EntityDescribers() {}

    private static final String NS = Constants.PLUGIN;

    public static void install(NumenApi numen) {
        numen.answer(Questions.ENTITY, "health", Describer.of(NS, Health.class, EntityDescribers::health).everyTurn());
        numen.answer(Questions.ENTITY, "hunger", Describer.of(NS, Hunger.class, EntityDescribers::hunger).everyTurn());
        numen.answer(Questions.ENTITY, "effects", Describer.of(NS, Effects.class, EntityDescribers::effects).everyTurn());
        numen.answer(Questions.ENTITY, "water", Describer.of(NS, Water.class, EntityDescribers::water).everyTurn());
        numen.answer(Questions.ENTITY, "riding", Describer.of(NS, Riding.class, EntityDescribers::riding).everyTurn());
        numen.answer(Questions.ENTITY, "gear", Describer.of(NS, Gear.class, EntityDescribers::gear).everyTurn());
        numen.answer(Questions.ENTITY, "hostile_mobs",
                Describer.of(NS, HostileMobs.class, EntityDescribers::hostileMobs).everyTurn());
        numen.answer(Questions.ENTITY, "movement", Describer.of(NS, Movement.class, EntityDescribers::movement));
        numen.answer(Questions.ENTITY, "location", Describer.of(NS, Location.class, EntityDescribers::location));
        numen.answer(Questions.ENTITY, "experience", Describer.of(NS, Experience.class, EntityDescribers::experience));
        numen.answer(Questions.ENTITY, "attributes", Describer.of(NS, Attributes.class, EntityDescribers::attributes));
        numen.answer(Questions.ENTITY, "respawn", Describer.of(NS, Respawn.class, EntityDescribers::respawn));
        numen.answer(Questions.ENTITY, "player", Describer.of(NS, PlayerFacts.class, EntityDescribers::player));
        numen.answer(Questions.ENTITY, "villager", Describer.of(NS, Villager.class, EntityDescribers::villager));
        numen.answer(Questions.ENTITY, "tame", Describer.of(NS, Tame.class, EntityDescribers::tame));
        numen.answer(Questions.ENTITY, "bobber", Describer.of(NS, Bobber.class, EntityDescribers::bobber));
    }

    // ---- 生命、饥饿 ----

    public record Health(@Doc("Health, for a living one.") double hp,
                         @Doc("The most health it can have.") double maxHp) {}

    private static Health health(NumenPlayer her, Entity entity) {
        return entity instanceof LivingEntity living ? new Health(living.getHealth(), living.getMaxHealth()) : null;
    }

    public record Hunger(@Doc("Food level, 0-20, for a player.") int hunger,
                         @Doc("Saturation: how long the food level holds before it starts to drop.") double saturation) {}

    private static Hunger hunger(NumenPlayer her, Entity entity) {
        return entity instanceof Player player
                ? new Hunger(player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel()) : null;
    }

    // ---- 效果 ----

    /** {@code secondsLeft} 是倒计时:这里交剩下的刻数,写进结果时由引擎换成整秒。 */
    public record Effect(@Doc("Its id, minecraft:speed.") String id,
                         @Doc("Its level: 1 is I, 2 is II.") int level,
                         @Countdown @Doc("Seconds left; not there while it never runs out.") Optional<Integer> secondsLeft,
                         @Doc("true when it never runs out.") Optional<Boolean> infinite) {}

    public record Effects(@Doc("The status effects on it now; none when it has none.") List<Effect> effects) {}

    private static Effects effects(NumenPlayer her, Entity entity) {
        if (!(entity instanceof LivingEntity living) || living.getActiveEffects().isEmpty()) {
            return null;
        }
        List<Effect> out = new ArrayList<>();
        for (MobEffectInstance effect : living.getActiveEffects()) {
            String id = effect.getEffect().unwrapKey().map(key -> key.identifier().toString()).orElse("unknown");
            out.add(effect.isInfiniteDuration()
                    ? new Effect(id, effect.getAmplifier() + 1, Optional.empty(), Optional.of(true))
                    : new Effect(id, effect.getAmplifier() + 1, Optional.of(effect.getDuration()), Optional.empty()));
        }
        return new Effects(out);
    }

    // ---- 水与氧气 ----

    public record Water(@Doc("It is in water (a fishing bobber: its line lies on the surface); there only while it is in "
            + "water or short of breath, else it is not in water.") boolean inWater,
                        @Doc("Its head is under water.") Optional<Boolean> headUnderWater,
                        @Doc("Breath left, in ticks; there only while it is in water or short of breath.") Optional<Integer> air,
                        @Doc("The most breath it holds, in ticks.") Optional<Integer> maxAir) {}

    /** 水里或不满的氧气才有话说:在陆地上气满着的活物、不在水里的浮漂没有这一段(她每一轮都读,没事就不写)。 */
    private static Water water(NumenPlayer her, Entity entity) {
        boolean living = entity instanceof LivingEntity;
        boolean shortOfBreath = living && entity.getAirSupply() < entity.getMaxAirSupply();
        if (!entity.isInWater() && !shortOfBreath) {
            return null;
        }
        return new Water(entity.isInWater(), living ? Optional.of(entity.isUnderWater()) : Optional.empty(),
                living ? Optional.of(entity.getAirSupply()) : Optional.empty(),
                living ? Optional.of(entity.getMaxAirSupply()) : Optional.empty());
    }

    // ---- 骑乘 ----

    public record Riding(@Doc("The id of the vehicle it rides.") String riding) {}

    private static Riding riding(NumenPlayer her, Entity entity) {
        return entity.getVehicle() == null ? null : new Riding(EntityLabel.of(entity.getVehicle()));
    }

    // ---- 手上与身上 ----

    public record Held(String item, int count) {}

    @Doc("What is in the hands.")
    public record Hands(Optional<Held> mainhand, Optional<Held> offhand) {}

    public record Gear(@Doc("What is in the hands; a hand that is empty is not there, nor is this when both are.")
                       Optional<Hands> hands,
                       @Doc("What is worn, slot name to item id (\"empty\" for an empty slot): head, chest, legs, feet, "
                               + "and the slots mods add (curios:ring); a slot name several slots share maps to a list. For "
                               + "an entity other than you, only when it wears something.")
                       Optional<Map<String, Object>> worn) {}

    private static Gear gear(NumenPlayer her, Entity entity) {
        if (!(entity instanceof LivingEntity living)) {
            return null;
        }
        Optional<Held> main = held(living.getMainHandItem());
        Optional<Held> off = held(living.getOffhandItem());
        Optional<Map<String, Object>> worn = worn(living);
        if (main.isEmpty() && off.isEmpty() && worn.isEmpty()) {
            return null;
        }
        return new Gear(main.isEmpty() && off.isEmpty() ? Optional.empty() : Optional.of(new Hands(main, off)), worn);
    }

    /** 原版的四个甲位,按这个先后(和原版穿戴来源的位置同名)。 */
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private static Optional<Held> held(ItemStack stack) {
        return stack.isEmpty() ? Optional.empty()
                : Optional.of(new Held(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
    }

    /**
     * 身上穿的:她自己是所有登记着的穿戴位置(原版四件甲与饰品栏,{@link NumenPlugins#gearSlots}),空位也列出,模型靠它知道有哪些位置名;
     * 别的活物是原版的四个甲位,穿着东西才说。
     */
    private static Optional<Map<String, Object>> worn(LivingEntity living) {
        Map<String, List<String>> bySlot = new LinkedHashMap<>();
        if (living instanceof NumenPlayer body) {
            for (GearSlot slot : NumenPlugins.gearSlots(body)) {
                bySlot.computeIfAbsent(slot.name(), name -> new ArrayList<>()).add(itemId(slot.worn()));
            }
        } else {
            boolean any = false;
            for (EquipmentSlot slot : ARMOR) {
                ItemStack stack = living.getItemBySlot(slot);
                any |= !stack.isEmpty();
                bySlot.computeIfAbsent(slot.getName(), name -> new ArrayList<>()).add(itemId(stack));
            }
            if (!any) {
                bySlot.clear();
            }
        }
        if (bySlot.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        bySlot.forEach((name, items) -> out.put(name, items.size() == 1 ? items.get(0) : items));
        return Optional.of(out);
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    // ---- 敌对生物逼近时 ----

    public record HostileMobs(@Doc("What your body does by itself when hostile mobs come at you, as your owner chose for "
            + "you: \"fight\" (it fights back and tells you once it is over; you are not woken meanwhile), \"flee\" (it runs "
            + "away and tells you once it is over; if it cannot get away it fights back; you are not woken meanwhile) or "
            + "\"nothing\" (it does nothing by itself: every hit on you is reported to you and what to do about it is up to "
            + "you). Only you have it.") String onHostileMobs) {}

    /** 只有同伴有:敌对生物逼近时身体怎么办是主人替每只同伴选的,选了什么也告诉她。 */
    private static HostileMobs hostileMobs(NumenPlayer her, Entity entity) {
        return entity instanceof NumenPlayer companion ? new HostileMobs(HostileResponse.of(companion).id()) : null;
    }

    // ---- 移动 ----

    public record Movement(@Doc("Standing on something.") boolean onGround,
                           @Doc("In lava.") boolean inLava,
                           @Doc("Creative flight is on: up in the air on purpose, flying or hovering; a player only.")
                           Optional<Boolean> flying,
                           @Doc("Gliding on an elytra.") Optional<Boolean> gliding) {}

    private static Movement movement(NumenPlayer her, Entity entity) {
        return new Movement(entity.onGround(), entity.isInLava(),
                entity instanceof ServerPlayer player ? Optional.of(Snapshots.flying(player)) : Optional.empty(),
                entity instanceof LivingEntity living ? Optional.of(living.isFallFlying()) : Optional.empty());
    }

    // ---- 朝向与所在 ----

    @Doc("Which way it looks.")
    public record Facing(@Doc("Degrees: 0 is south, 90 west, 180 north, -90 east.") double yaw,
                         @Doc("Degrees: -90 straight up, 0 the horizon, 90 straight down.") double pitch) {}

    public record Location(@Doc("The way it looks from where it stands.") Facing facing,
                           @Doc("The dimension it is in, minecraft:overworld.") String dimension,
                           @Doc("The biome it stands in.") String biome,
                           @Doc("Structures it stands in.") List<String> structures) {}

    private static Location location(NumenPlayer her, Entity entity) {
        List<String> structures = new ArrayList<>();
        if (entity.level() instanceof ServerLevel level) {
            Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
            for (Structure structure : level.structureManager().getAllStructuresAt(entity.blockPosition()).keySet()) {
                Identifier key = registry.getKey(structure);
                if (key != null) {
                    structures.add(key.toString());
                }
            }
        }
        return new Location(new Facing(entity.getYRot(), entity.getXRot()),
                entity.level().dimension().identifier().toString(),
                entity.level().getBiome(entity.blockPosition()).unwrapKey().map(key -> key.identifier().toString())
                        .orElse("unknown"),
                structures);
    }

    // ---- 经验 ----

    public record Levels(int level, @Doc("Experience points in all.") int points,
                         @Doc("How far the bar to the next level is, 0-1.") double progress) {}

    public record Experience(@Doc("Its experience, for a player.") Levels experience) {}

    private static Experience experience(NumenPlayer her, Entity entity) {
        return entity instanceof Player player
                ? new Experience(new Levels(player.experienceLevel, player.totalExperience, player.experienceProgress))
                : null;
    }

    // ---- 属性 ----

    public record Attributes(@Doc("Every attribute it has, id to value (minecraft:generic.max_health); the ones mods add "
            + "are in it too.") Map<String, Double> attributes) {}

    private static Attributes attributes(NumenPlayer her, Entity entity) {
        if (!(entity instanceof LivingEntity living)) {
            return null;
        }
        Map<String, Double> out = new TreeMap<>();
        for (Holder.Reference<Attribute> attribute : BuiltInRegistries.ATTRIBUTE.listElements().toList()) {
            if (living.getAttributes().hasAttribute(attribute)) {
                out.put(attribute.key().identifier().toString(), living.getAttributes().getValue(attribute));
            }
        }
        return new Attributes(out);
    }

    // ---- 重生点 ----

    @Doc("Where a player comes back after dying.")
    public record Spawn(BlockPos pos,
                        String dimension,
                        @Doc("The block there now; not there while that place is not loaded.") Optional<String> block,
                        @Doc("A respawn anchor's charges.") Optional<Integer> charges) {}

    public record Respawn(@Doc("The respawn point of a player; not there without one. Read as it is stored: nothing is "
            + "checked, so a bed that is gone shows up here.") Spawn respawn) {}

    /** 读存下来的重生点与那里现在的方块;不走原版的重生判定(那一步会消耗重生锚的能量)。 */
    private static Respawn respawn(NumenPlayer her, Entity entity) {
        if (!(entity instanceof ServerPlayer player) || player.getRespawnConfig() == null) {
            return null;
        }
        LevelData.RespawnData stored = player.getRespawnConfig().respawnData();
        BlockPos pos = stored.pos();
        ServerLevel level = her.level().getServer().getLevel(stored.dimension());
        BlockState state = level != null && level.isLoaded(pos) ? level.getBlockState(pos) : null;
        return new Respawn(new Spawn(pos, stored.dimension().identifier().toString(),
                state == null ? Optional.empty()
                        : Optional.of(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()),
                state != null && state.getBlock() instanceof RespawnAnchorBlock
                        ? Optional.of(state.getValue(RespawnAnchorBlock.CHARGE)) : Optional.empty()));
    }

    // ---- 游戏模式与背包格 ----

    public record Slots(int used, int total) {}

    public record PlayerFacts(@Doc("survival, creative, adventure or spectator.") String gameMode,
                              @Doc("How many backpack slots hold something, of how many.") Slots backpackSlots) {}

    private static PlayerFacts player(NumenPlayer her, Entity entity) {
        if (!(entity instanceof ServerPlayer player)) {
            return null;
        }
        var inventory = player.getInventory();
        int used = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (!inventory.getItem(i).isEmpty()) {
                used++;
            }
        }
        return new PlayerFacts(WorkProfile.mode(player).getName(), new Slots(used, inventory.getContainerSize()));
    }

    // ---- 村民、驯服、浮漂 ----

    public record Villager(@Doc("The profession id (minecraft:none without a job).") String profession,
                           @Doc("The trade level, 1-5.") int tradeLevel) {}

    /** 带着职业数据的(村民、僵尸村民):职业的 id 与等级。 */
    private static Villager villager(NumenPlayer her, Entity entity) {
        if (!(entity instanceof VillagerDataHolder holder)) {
            return null;
        }
        VillagerData data = holder.getVillagerData();
        return new Villager(BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.profession().value()).toString(), data.level());
    }

    public record Tame(@Doc("It is tamed.") boolean tamed,
                       @Doc("It was told to sit; on animals that can be told to.") Optional<Boolean> sitting,
                       @Doc("It wears a saddle; on a mount that wears one or can be given one now.") Optional<Boolean> saddled) {}

    /**
     * 能驯服的动物:驯没驯服;原版有"坐下"这道命令的(狼、猫、鹦鹉)带上是不是被叫坐下了,马这一类带上备没备鞍(此刻备着,或原版说
     * 此刻能备:没驯服的、幼年的、羊驼都不能)。
     */
    private static Tame tame(NumenPlayer her, Entity entity) {
        if (entity instanceof TamableAnimal pet) {
            return new Tame(pet.isTame(), Optional.of(pet.isOrderedToSit()), Optional.empty());
        }
        if (entity instanceof AbstractHorse horse) {
            return new Tame(horse.isTamed(), Optional.empty(),
                    horse.isSaddled() || horse.isEquippableInSlot(new ItemStack(Items.SADDLE), EquipmentSlot.SADDLE) ? Optional.of(horse.isSaddled()) : Optional.empty());
        }
        return null;
    }

    public record Bobber(@Doc("A fish is biting right now: reeling in catches it only then.") boolean bite,
                         @Doc("The id of the entity it is stuck in instead of coming to rest in water.")
                         Optional<String> hooked) {}

    /**
     * 抛出去的浮漂:此刻有没有鱼咬着(原版的咬钩倒计时大于 0,这段时间里收线才有东西);钩在一只实体身上的带上那只实体(原版这时不等鱼,
     * 收线是把它拽过来)。落没落在水里是实体通用的 {@code in_water},它是谁抛的是"这是谁的"那个问题答的。
     */
    private static Bobber bobber(NumenPlayer her, Entity entity) {
        return entity instanceof FishingHook hook
                ? new Bobber(NumenServices.VANILLA.biteCountdown(hook) > 0,
                        Optional.ofNullable(hook.getHookedIn()).map(EntityLabel::of))
                : null;
    }
}
