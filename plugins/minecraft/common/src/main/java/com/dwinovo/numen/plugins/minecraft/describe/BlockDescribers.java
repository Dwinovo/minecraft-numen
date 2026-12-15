package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.BodyCompat;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.api.platform.services.BlockStorageReading;
import com.dwinovo.numen.api.sdk.Countdown;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.tools.Signs;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 原版里"这一格方块是什么"的回答者,每个说它负责的那几个字段:状态与形状、挖它要什么、够不够得着、告示牌上的字、里面存着的物品流体能量、
 * 熔炉烧到哪了。字段摊在结果里和指认用的几项(name、pos、distance)同一层({@link Questions#BLOCK})。经插件的门登记({@link #install}),
 * 和模组的回答者同一个写法;多认一样就是在这里多写一个、列进 {@link #install}。
 */
public final class BlockDescribers {

    private BlockDescribers() {}

    private static final String NS = Constants.PLUGIN;

    public static void install(NumenApi numen) {
        numen.answer(Questions.BLOCK, "shape", Describer.of(NS, Shape.class, BlockDescribers::shape));
        numen.answer(Questions.BLOCK, "digging", Describer.of(NS, Digging.class, BlockDescribers::digging));
        numen.answer(Questions.BLOCK, "reach", Describer.of(NS, Reach.class, BlockDescribers::reach));
        numen.answer(Questions.BLOCK, "sign", Describer.of(NS, Sign.class, BlockDescribers::sign));
        numen.answer(Questions.BLOCK, "storage", Describer.of(NS, Storage.class, BlockDescribers::storage));
        numen.answer(Questions.BLOCK, "furnace", Describer.of(NS, Furnace.class, BlockDescribers::furnace));
    }

    // ---- 状态与形状 ----

    public record Shape(@Doc("Its state, facing = \"north\" ...; not there for a block without state.")
                        Optional<Map<String, String>> properties,
                        boolean isAir,
                        boolean isSolid,
                        boolean isLiquid) {}

    @SuppressWarnings("deprecation")  // BlockBehaviour.isSolid() 带的是 Mojang 的"别覆写"标记,不是要淘汰
    private static Shape shape(NumenPlayer her, BlockPos pos) {
        BlockState state = her.level().getBlockState(pos);
        // 方块状态(末地门框的 has_eye/facing、楼梯朝向……):没有就不出这一项
        Optional<Map<String, String>> properties = Optional.empty();
        if (!state.getProperties().isEmpty()) {
            Map<String, String> props = new LinkedHashMap<>();
            for (Property<?> p : state.getProperties()) {
                props.put(p.getName(), propValue(state, p));
            }
            properties = Optional.of(props);
        }
        return new Shape(properties, state.isAir(), state.isSolid(), !state.getFluidState().isEmpty());
    }

    /** 一个方块状态属性写成的值("true"、"north")。 */
    private static <T extends Comparable<T>> String propValue(BlockState state, Property<T> p) {
        return p.getName(state.getValue(p));
    }

    // ---- 挖它要什么 ----

    public record Digging(@Doc("How long it takes to dig; negative for one that cannot be.") double hardness,
                          @Doc("It cannot be broken (bedrock).") boolean unbreakable,
                          @Doc("It drops nothing without the right tool.") boolean needsCorrectTool,
                          @Doc("The tool in your main hand is the right one for it.") boolean currentHandCorrectTool) {}

    private static Digging digging(NumenPlayer her, BlockPos pos) {
        BlockState state = her.level().getBlockState(pos);
        float hardness = state.getDestroySpeed(her.level(), pos);
        ItemStack hand = her.getMainHandItem();
        return new Digging(hardness, hardness < 0, state.requiresCorrectToolForDrops(), hand.isCorrectToolForDrops(state));
    }

    public record Reach(@Doc("It is within your reach.") boolean inReach) {}

    private static Reach reach(NumenPlayer her, BlockPos pos) {
        return new Reach(BodyCompat.canReachBlock(her, pos, 0.0));
    }

    // ---- 告示牌 ----

    public record Sign(@Doc("The four lines of the front.") List<String> front,
                       @Doc("The four lines of the back.") List<String> back,
                       @Doc("It is waxed: its text can no longer be edited.") boolean waxed) {}

    /** 告示牌:两面的字,涂没涂蜡;每面四行都在(空行是 {@code ""}),她要改哪一行数得出来。 */
    private static Sign sign(NumenPlayer her, BlockPos pos) {
        return her.level().getBlockEntity(pos) instanceof SignBlockEntity sign ? sign(Signs.read(sign)) : null;
    }

    static Sign sign(Signs.Text text) {
        return new Sign(text.front(), text.back(), text.waxed());
    }

    // ---- 存储 ----

    public record ItemInSlot(@Doc("The slot, counted from 0 within its inventory.") int slot, String item, long count) {}

    public record ItemStorage(@Doc("The faces it is reached from (all = no particular face).") List<String> sides,
                              @Doc("How many slots it has.") int slots,
                              @Doc("One entry per slot that is not empty.") List<ItemInSlot> items) {}

    public record Tank(@Doc("What it holds; not there while it is empty.") Optional<String> fluid,
                       long amountMb, long capacityMb) {}

    public record FluidStorage(List<String> sides, List<Tank> tanks) {}

    public record EnergyStorage(long storedFe, long capacityFe, boolean accepts, boolean provides) {}

    public record Storage(@Doc("Its item storages, on a block that exposes them the way chests and furnaces do. A block "
            + "that shows different slots on different faces (a furnace) has several, and the same items can be in more "
            + "than one of them.") Optional<List<ItemStorage>> inventories,
                          @Doc("Its fluid storages.") Optional<List<FluidStorage>> fluids,
                          @Doc("Its energy.") Optional<EnergyStorage> energy) {}

    /**
     * 一格方块里存着什么:经加载器的标准存储读,不开界面(箱子、熔炉、大多数模组的机器储罐电池)。不露出标准存储的方块没有这一条;
     * 存储网络的终端只露出它自己那一小块。
     */
    private static Storage storage(NumenPlayer her, BlockPos pos) {
        return storage(Services.caps().read(her.level(), pos));
    }

    /**
     * 一份存储读数写成的字段,读数里没有的那一类不写。同一份存储从几面露出只列一次(读数已经并好);一格方块从不同的面露出不同的几格时
     * (熔炉)是几项,格子会重复出现在几项里。什么都没读到是 null。
     */
    static Storage storage(BlockStorageReading reading) {
        Optional<List<ItemStorage>> inventories = Optional.empty();
        if (!reading.items().isEmpty()) {
            List<ItemStorage> list = new ArrayList<>();
            for (BlockStorageReading.Exposed<BlockStorageReading.ItemInventory> exposed : reading.items()) {
                List<BlockStorageReading.ItemSlot> slots = exposed.storage().slots();
                List<ItemInSlot> items = new ArrayList<>();
                for (int s = 0; s < slots.size(); s++) {
                    BlockStorageReading.ItemSlot slot = slots.get(s);
                    if (!slot.isEmpty()) {
                        items.add(new ItemInSlot(s, slot.id(), slot.count()));
                    }
                }
                list.add(new ItemStorage(exposed.sides(), slots.size(), items));
            }
            inventories = Optional.of(list);
        }
        Optional<List<FluidStorage>> fluids = Optional.empty();
        if (!reading.fluids().isEmpty()) {
            List<FluidStorage> list = new ArrayList<>();
            for (BlockStorageReading.Exposed<BlockStorageReading.FluidTanks> exposed : reading.fluids()) {
                List<Tank> tanks = new ArrayList<>();
                for (BlockStorageReading.FluidTank tank : exposed.storage().tanks()) {
                    tanks.add(new Tank(Optional.ofNullable(tank.id()), tank.amountMb(), tank.capacityMb()));
                }
                list.add(new FluidStorage(exposed.sides(), tanks));
            }
            fluids = Optional.of(list);
        }
        BlockStorageReading.Energy energy = reading.energy();
        if (inventories.isEmpty() && fluids.isEmpty() && energy == null) {
            return null;
        }
        return new Storage(inventories, fluids, energy == null ? Optional.empty()
                : Optional.of(new EnergyStorage(energy.stored(), energy.max(), energy.accepts(), energy.provides())));
    }

    // ---- 熔炉 ----

    public record Furnace(@Countdown @Doc("How long the fuel being burned lasts; only while it burns.") Optional<Integer> fuelSeconds,
                          @Doc("How far the item being cooked is; only while one is cooking.") Optional<Integer> cookPercent,
                          @Countdown @Doc("How long until it is done; only while it cooks and fuel burns: without fire the "
                                  + "progress goes back down.") Optional<Integer> cookSecondsLeft) {}

    /**
     * 熔炉、高炉、烟熏炉:燃料还烧多久、正在烧的那一件烧到哪了。这三个数方块实体不对外给,读它自己存盘的那份数据
     * ({@code BurnTime}、{@code CookTime}、{@code CookTimeTotal},单位都是刻)。
     */
    private static Furnace furnace(NumenPlayer her, BlockPos pos) {
        if (!(her.level().getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace)) {
            return null;
        }
        CompoundTag saved = furnace.saveWithoutMetadata();
        return furnace(saved.getInt("BurnTime"), saved.getInt("CookTime"), saved.getInt("CookTimeTotal"));
    }

    /**
     * 一座炉的进度,不成立的不写:{@code fuel_seconds} 是这份燃料还烧几秒(火着着才有);{@code cook_percent} 是正在烧的那一件
     * 烧了百分之几(有东西在烧才有);{@code cook_seconds_left} 是它还要几秒(火着着才有:没有火时原版让进度往回退,"还要几秒"不成立)。
     * 两个秒数是倒计时({@link Countdown}):这里交的是刻数,写进结果时由引擎换成整秒。空着又没火的炉一个字段也没有,是 null。
     *
     * @param burnTicks  这份燃料还烧几刻
     * @param cookTicks  正在烧的那一件已经烧了几刻
     * @param totalTicks 烧好它一共要几刻
     */
    static Furnace furnace(int burnTicks, int cookTicks, int totalTicks) {
        Optional<Integer> fuel = burnTicks > 0 ? Optional.of(burnTicks) : Optional.empty();
        boolean cooking = cookTicks > 0 && totalTicks > 0;
        if (fuel.isEmpty() && !cooking) {
            return null;
        }
        return new Furnace(fuel, cooking ? Optional.of(Math.min(100, cookTicks * 100 / totalTicks)) : Optional.empty(),
                cooking && burnTicks > 0 ? Optional.of(Math.max(0, totalTicks - cookTicks))
                        : Optional.empty());
    }
}
