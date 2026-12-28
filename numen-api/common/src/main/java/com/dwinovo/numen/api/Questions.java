package com.dwinovo.numen.api;

import com.dwinovo.numen.api.block.BlockTouch;
import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.ClickActions;
import com.dwinovo.numen.api.entity.GridRecipe;
import com.dwinovo.numen.api.permission.BlockOwner;
import com.dwinovo.numen.api.permission.EntityOwner;
import com.dwinovo.numen.api.permission.Owners;
import com.dwinovo.numen.api.permission.Answerer;
import com.dwinovo.numen.api.permission.Ownership;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.EntityName;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.Set;

/**
 * Numen API 自己出的题,都列在这里。回答者经 {@link NumenApi#answer} 登记;原版的回答由 Numen 从同一扇门登记,和插件一个写法。
 */
public final class Questions {

    private Questions() {}

    /**
     * 这一格方块是什么:她细看一格时,每个回答者说它认得的那部分(告示牌上的字、里面存着什么、硬度、你的模组的机器在干什么),字段摊在
     * 结果里和指认用的几项同一层。见 {@link Describer}。指认用的 {@code name}(方块 id)、{@code pos}、{@code distance} 出题的一方占着,
     * 回答者声明不了。
     */
    public static final Question<Describer<BlockPos>> BLOCK =
            Question.of("block", Set.of("name", "pos", "distance"), Describer::names);

    /**
     * 这只实体是什么:她细看一只实体时,每个回答者说它认得的那部分(血量、效果、村民的职业、驯没驯服),字段摊在结果里和指认用的几项
     * 同一层。她自己、主人、村民问的是同一道题。见 {@link Describer}。指认用的 {@code id}、{@code type}、{@code pos}、{@code name}、
     * {@code category}、{@code distance}、{@code owner}(归属来自 {@link #ENTITY_OWNER}、名字来自 {@link #ENTITY_NAME})出题的一方占着,
     * 回答者声明不了。
     */
    public static final Question<Describer<Entity>> ENTITY = Question.of("entity",
            Set.of("id", "type", "pos", "name", "category", "distance", "owner"), Describer::names);

    /**
     * 这一叠物品和一件新物品有什么不一样:每个回答者说它认得的那部分(附魔、里面装着什么、你的模组存在物品上的数据),字段摊在结果里和指认
     * 用的几项同一层。和新物品没有区别的一叠没人说话。背包清单里的每一种、回执里写到的每一叠都问一圈
     * ({@link com.dwinovo.numen.api.entity.StackLabel}),比细看一格方块问得勤。回答者只读这一叠,不改它。见 {@link Describer}。
     * 指认用的 {@code item}、{@code count}、{@code kind} 出题的一方占着,回答者声明不了。
     */
    public static final Question<Describer<ItemStack>> ITEM = Question.of("item",
            Set.of("item", "count", "kind"), Describer::names);

    /** 单人私聊。客户端只做整句匹配，返回的只读查询在集成服务器主线程执行。 */
    public static final Question<java.util.function.Function<String, LocalQuery>> LOCAL_QUERY =
            Question.of("local_query");

    @FunctionalInterface
    public interface LocalQuery {
        net.minecraft.network.chat.Component answer(net.minecraft.server.level.ServerPlayer owner,
                                                     com.dwinovo.numen.api.entity.NumenPlayer companion);
    }

    /**
     * 手里拿着这一叠、右键按在方块的这一面上,会对世界做哪几件事:每个回答者说它认得的那种物品(方块物品放下一格、桶倒出液体、
     * 你的模组的放置类物品)。说出来的动作在按下去之前交权限层裁决,和"用这一格"那一问合成一张单。见 {@link ClickActions}。
     */
    public static final Question<ClickActions> CLICK = Question.of("click");

    /**
     * 这个动作、这个对象,许不许:每个回答者说它懂的那部分——不许、要问、许、不表态——权限层把一圈回答合成一个结果
     * (不许 > 主人的名单 > 要问 > 许 > 主人给这种动作定的档)。回答者只说自己懂的,互相不知道对方。内置的回答者只有"归属"
     * ({@link Ownership}):别人的不许,主人的要问。见 {@link Answerer}。
     */
    public static final Question<Answerer> PERMIT = Question.of("permit");

    static {
        PERMIT.register(Ownership.NAME, new Ownership());
    }

    /**
     * 这只实体是谁的:每个回答者说它认得的那一类(原版的驯服记录、你的模组自己记的主人),是某个人的就交回那个人。没人回答就是没主人的。
     * 权限层的归属、她每轮看四周、感知函数里的 owner 问的都是这一圈({@link Owners})。见 {@link EntityOwner}。
     */
    public static final Question<EntityOwner> ENTITY_OWNER = Question.of("entity_owner");

    /**
     * 这一格方块是谁的:知道哪些格子有主人的一方(领地模组的插件)回答,先在主线程上交回她身边一片的查表,之后逐格问那份查表。
     * 没人回答就是没主人的;原版里方块没有主人,所以没有原版的回答者。见 {@link BlockOwner}。
     */
    public static final Question<BlockOwner> BLOCK_OWNER = Question.of("block_owner");

    /**
     * 这只实体叫什么:每个回答者说它认得的那一类(玩家的名字、命名牌起的名字、你的模组的实体自己的名字)。没人回答就是没有名字的,
     * 只有身份。写给模型的每一处实体、感知函数里的 name 问的都是这一圈({@link EntityLabel#name})。见 {@link EntityName}。
     */
    public static final Question<EntityName> ENTITY_NAME = Question.of("entity_name");

    /**
     * 身体碰到这种方块会怎样:每个回答者说它认得的那些方块状态各有哪几条事实(碰了伤身、会触发、一踩就坏、落上去才坏)。没人回答就是
     * 普通方块。寻路按状态记着答案,登记表一变就重问。见 {@link BlockTouch}。
     */
    public static final Question<BlockTouch> BLOCK_TOUCH = Question.of("block_touch");

    /**
     * 想让这个合成格出这条配方,有什么办法:每个回答者交出它的办法(原版:把这条当优先配方来算;管选配方的模组:在它那里选中这条)。
     * 合成摆好料后挨个试,结果格出对了就停。见 {@link GridRecipe}。
     */
    public static final Question<GridRecipe> GRID_RECIPE = Question.of("grid_recipe");
}
