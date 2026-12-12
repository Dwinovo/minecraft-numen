package com.dwinovo.numen.plugins.minecraft.pathing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.EntityDimensions;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.plugins.minecraft.pathing.api.VanillaTouch;
import com.dwinovo.numen.plugins.minecraft.pathing.world.BodyStats;

/**
 * 单测的原版环境:引导注册表,再用原版自己的标签加载器从原版数据包读出方块与流体标签绑上——{@code Bootstrap} 只建注册表、
 * 不加载数据包,不绑的话 {@code #minecraft:climbable}、{@code #minecraft:fire}、水与岩浆的流体标签都是空的。读的是类路径上
 * 原版 jar 里的数据,与服务器启动时读的是同一份。引导或读标签失败就抛出,测试随之失败,不跳过。
 */
public final class Vanilla {

    /** 原版玩家的身体:宽 0.6、站立高 1.8 眼高 1.62;迈步 0.6、起跳 0.42、重力 0.08;生存交互距离 4.5。 */
    public static final BodyStats SURVIVAL;
    /** 同一具身体在创造模式下:交互距离 5。 */
    public static final BodyStats CREATIVE;
    /** 同一具生存模式的身体穿上皮靴:细雪托得住它。 */
    public static final BodyStats LEATHER_BOOTS;
    /** 同一具生存模式的身体穿上带冰霜行者的靴子:静水面冻得住。 */
    public static final BodyStats FROST_WALKER;

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try (MultiPackResourceManager data = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource().fullResources()))) {
            bindTags(BuiltInRegistries.BLOCK, data);
            bindTags(BuiltInRegistries.FLUID, data);
        }
        bindComponents();
        // 寻路问"碰了会怎样"问的是登记着的回答者:单测与规划评测里没有插件的门,原版那一份直接登记在题上,和 Minecraft 插件登记的是同一个类
        touch = Questions.BLOCK_TOUCH.register("vanilla", new VanillaTouch());
        EntityDimensions standing = EntityDimensions.scalable(0.6F, 1.8F).withEyeHeight(1.62F);
        SURVIVAL = new BodyStats(standing, 0.6, 0.42F, 0.08, 0.1, 4.5, false, false);
        CREATIVE = new BodyStats(standing, 0.6, 0.42F, 0.08, 0.1, 5.0, false, false);
        LEATHER_BOOTS = new BodyStats(standing, 0.6, 0.42F, 0.08, 0.1, 4.5, true, false);
        FROST_WALKER = new BodyStats(standing, 0.6, 0.42F, 0.08, 0.1, 4.5, false, true);
    }

    /** 这里登记的原版"碰了会怎样"回答者的句柄;交给了插件的门({@link #yieldTouchToPlugin})之后为 null。 */
    private static Handle touch;

    private Vanilla() {}

    /**
     * 装上完整的 Numen(Minecraft 插件经门登记同一个原版回答者)之前调:题里原版那一份只能有一个,这里登记的撤回,由插件的门登记的取代它。
     * 没装完整的 Numen 的测试与规划评测不调,用的就是这里登记的。
     */
    public static synchronized void yieldTouchToPlugin() {
        if (touch != null) {
            touch.close();
            touch = null;
        }
    }

    /** 触发引导。各测试类在 {@code @BeforeAll} 里调;引导只在第一次发生。 */
    public static void boot() {
        // 类初始化即引导
    }

    /**
     * 26.1 起物品的 DataComponentMap 不再存在 Item 上,由数据包加载期的 DataComponentInitializers 绑定;只做 Bootstrap
     * 的引导里没有这一步,构造 ItemStack 会抛 "Components not bound yet"。用原版自己的管线(与服务器加载数据包同源)在静态
     * 注册表上补绑一遍;上下文取 {@link VanillaRegistries#createWorldLookup()}——静态加全部数据包注册表的引导内容,标签一律空集。
     */
    private static void bindComponents() {
        var provider = VanillaRegistries.createWorldLookup();
        for (DataComponentInitializers.PendingComponents<?> pending
                : BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(provider)) {
            pending.apply();
        }
    }

    /**
     * 原版数据包里这个注册表的标签装上去。注册表引导完就冻结了,冻结的注册表拒绝直写标签;原版服务器装数据包走的是
     * {@code prepareTagReload(...).apply()},这里走同一条路。
     */
    @SuppressWarnings("unchecked")
    private static <T> void bindTags(Registry<T> registry, ResourceManager data) {
        TagLoader<Holder<T>> loader = new TagLoader<>(
                (TagLoader.ElementLookup<Holder<T>>) TagLoader.ElementLookup.fromFrozenRegistry(registry),
                Registries.tagsDirPath(registry.key()));
        Map<Identifier, List<Holder<T>>> loaded = loader.build(loader.load(data));
        if (loaded.isEmpty()) {
            throw new IllegalStateException("no tags were read from the vanilla data pack for " + registry.key());
        }
        Map<TagKey<T>, List<Holder<T>>> tags = new HashMap<>();
        loaded.forEach((id, members) -> tags.put(TagKey.create(registry.key(), id), List.copyOf(members)));
        registry.prepareTagReload(new TagLoader.LoadResult<>(registry.key(), tags)).apply();
    }
}
