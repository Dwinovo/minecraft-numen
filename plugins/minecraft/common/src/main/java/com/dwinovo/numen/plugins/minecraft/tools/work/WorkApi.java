package com.dwinovo.numen.plugins.minecraft.tools.work;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask;
import com.dwinovo.numen.plugins.minecraft.tools.BlockActionOps;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.Rest;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.sdk.Target;

import java.util.List;
import java.util.Optional;

/**
 * {@code minecraft.work}:采集类的活——挖方块。占身体,进任务槽;开始不了的(手够得着的一格都没有……)受理之前就当场失败,判据在任务里。
 *
 * <p>{@code dig} 挖点名的格:手够得着的先挖,够不着的走到够得着剩下最多格的地方再挖,不捡;挖出来的照原版落在地上,交回的值里
 * 说挖出了什么、其中哪几件此刻还在地上({@link DigCompanionTask})。这里没有捡东西的函数:原版玩家走近掉落物就捡起来,所以捡就是
 * 走到掉落物跟前({@code minecraft.move.walk}),一件件走由她的程序写。钓鱼在库里({@code minecraft.work.fish}):抛竿收线是右键,
 * 浮漂怎样了是看出来的,这里没有钓鱼的活。组合交给脚本。
 */
public final class WorkApi {

    private WorkApi() {}

    public static void install(NumenApi numen) {
        numen.codec(Selection.class, Selection.CODEC);
        numen.api("work", "Gathering where you stand: digging blocks within reach. minecraft.work.fish "
                + "(library) casts a fishing rod at a water cell and reels in what bites.", WorkApi.class);
    }

    /** 挖哪几格、至多几格。 */
    public record Dig(@Doc("What to dig, as many as you like: a Block from a query is dug only while that cell still "
            + "holds that block; a Pos is dug whatever it holds, air and fluid skipped; a list of them "
            + "(from minecraft.scan.blocks or minecraft.scan.vein) is each of its cells.") @Rest List<Selection> blocks,
                      @Doc("How many cells to dig at most (up to " + BlockActionOps.MAX_DIG_COUNT + ").")
                      @Omitted("dig every cell of it") Optional<Integer> count) {}

    /** 点名的几格读成格子的那一步在 {@link BlockActionOps#dig},挖不挖得成、够不够得着在任务受理之前的准备里判。 */
    @Fn("Dig the given blocks, walking up to those out of reach.")
    @Example("minecraft.work.dig({name = \"minecraft:iron_ore\", pos = {x = 120, y = 12, z = -35}}, "
            + "{name = \"minecraft:iron_ore\", pos = {x = 121, y = 12, z = -35}})")
    @Example("minecraft.work.dig({x = 120, y = 12, z = -35})")
    @Example("local r = minecraft.work.dig({{x = 120, y = 64, z = -35}, {x = 120, y = 65, z = -35}}, {count = 1})\n"
            + "print(r.dug, r.left, r.out_of_reach, #r.drops, #r.on_ground)")
    @Example("local ore = minecraft.scan.nearest_block(\"minecraft:iron_ore\")\n"
            + "if ore then\n"
            + "  local r = minecraft.work.dig(minecraft.scan.vein(ore))\n"
            + "  for _, item in ipairs(r.on_ground) do pcall(minecraft.move.walk, item) end\n"
            + "end")
    @Note("A list of Blocks from `minecraft.scan.blocks` or `minecraft.scan.vein`, or a Block from "
            + "`minecraft.scan.nearest_block`, goes in as it is: a whole vein is "
            + "`minecraft.work.dig(minecraft.scan.vein(ore))`.")
    @Note("Digs what your hand reaches from where you stand; what is out of reach it walks to, standing where the hand "
            + "reaches the most of what is left, and digs on, until all of it is dug or it can't get to the rest. The "
            + "walk goes its own way like `minecraft.move.walk`, digging and building only when it finds no way on foot, and is "
            + "told in the result.")
    @Note("Reach is the only condition: a block your hand reaches is dug whatever stands between you and it, and what "
            + "stands between is left alone.")
    @Note("It digs and does not pick up. What you dig out drops on the ground as it does for a player, the blocks the "
            + "walk digs included: the result lists what dropped (drops) and those of them still lying there when it "
            + "ended (on_ground, each an Item as `minecraft.scan.entities` lists it). It ends once they have come to rest and "
            + "can be picked up. Walking to a dropped item picks it "
            + "up (`minecraft.move.walk(item)`); a drop you stood next to may be in your inventory already, so "
            + "on_ground can hold less than drops. Drops lying close together are taken together or merge into one "
            + "pile, and a walk to one that is gone by then fails with not_found: wrap each walk in pcall.")
    @Note("Background work: before it starts it checks something can be dug and is allowed, within reach or by "
            + "walking up to it; when nothing is, it fails with kind denied, failed or out_of_reach "
            + "and says why — no task starts and whatever you were doing goes on. It returns when the job ends: how "
            + "many cells it dug and how many are still out of reach, the nearest of them as a pos.")
    @Note("Takes, for each block, the tool you carry that digs it fastest. It digs what you give it whether or not "
            + "anything drops: stone dug by hand or diamond ore dug with a wooden pickaxe is gone and drops nothing, "
            + "and the result says how many cells dropped nothing (without_drops). To know beforehand, "
            + "`minecraft.scan.block` says whether the tool in your hand makes a block drop.")
    @Note("Asks your owner before breaking a named block their rules want asked about; a refusal stops the job with "
            + "the reason.")
    @SeeAlso({"minecraft.move.walk", "minecraft.scan.blocks", "minecraft.scan.vein", "minecraft.scan.block", "minecraft.scan.entities",
            "numen.task.stop"})
    public static Job<DigCompanionTask.Dug> dig(ServerCall call, Dig args) {
        return Job.of(BlockActionOps.dig(call, args.blocks().stream().flatMap(s -> s.targets().stream()).toList(),
                args.count().orElse(null)));
    }
}
