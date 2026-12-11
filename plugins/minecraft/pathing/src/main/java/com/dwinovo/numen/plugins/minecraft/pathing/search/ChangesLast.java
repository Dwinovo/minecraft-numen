package com.dwinovo.numen.plugins.minecraft.pathing.search;

import java.util.function.BooleanSupplier;

/**
 * 改地形排在后面:规格许挖或许放的搜索,先按不改地形搜一遍,到了这次搜索要去的地方(目标,或这一段的终点)就交这条路;没到,
 * 才按原规格搜,交它的结论。规格本来就不改地形的,只有原来那一遍。
 *
 * <p>价钱只回答"哪条路快"。"为了快值不值得改世界"不是能折成几刻去比的东西:折成价钱就有一个兑换率,绕路一超过它她就垫方块、
 * 挖墙,而加权的搜索交出的路本来就不保证最便宜({@link AStar#WEIGHT}),改地形的路又总是最直的那条。所以它是先后次序,写在这里,
 * 只此一处;挖与放的价钱({@code RouteSpec} 的 {@code placeCost}、{@code breakPenalty})只在第二遍里管"哪种改法最省"。
 *
 * <p>"不改地形走不走得到"在开阔的世界里证不出来,问的是"在规定的工作量里找没找到":搜空了(四周封死)与看够了还没结论都算没找到。
 * 工作量按展开的节点数计({@link #NODES}),不看表——按表的话机器一忙,同一个地方有时走有时垫。很远的绕路落在这个量之外,她就
 * 改地形;远的目的地是一段一段走的,每一段各问一次,所以是走到跟前被挡住了才改。
 *
 * <p>两遍是同一个问题:同一份快照、起点、目标、段终点与这一趟的记忆,估价也是同一份({@link AStar#measure},按原规格量——
 * 对步子更少的第一遍仍是下界)。这样起点估价(一趟的总预算按它定)与"近了一段"在两遍里是同一个意思,不因哪一遍交的路而变。
 * 第一遍没到时它的半程与抬高的估价都不要:那是对着"不改地形"学的,比原规格的真实代价高,写进这一趟的记忆会把第二遍挡在外面。
 * 两遍展开的节点合计进结论({@link SearchResult#expanded}),一趟想了多少,两遍都算。
 */
final class ChangesLast {

    /**
     * 第一遍最多展开几个节点。近处有路时很快就找到:规划评测(dev,可挖可垫的 351 趟)里答上的那些次展开数中位 76 个、九成在
     * 1700 以内。扫过 1000、2000、4000、6000、15000:到达都不少于只比价钱时(15000 除外,一趟因第一遍花掉总预算而放弃);
     * 改了地形的趟从 262 降到 156、147、140、139、127,越往上多省的越少,换来的是很远的绕路——比从前慢一倍以上的趟
     * 1、2、5、6、8 趟,最慢的 2.4、3.3、4.5、4.5、7.1 倍(15000 时一趟从 21 步垫 7 格变成 159 步不垫)。取 2000:整趟耗时合计不变,
     * 没找到时每次搜索晚约 0.02 到 0.04 秒(ADR 0046)。
     */
    static final int NODES = 2000;

    private ChangesLast() {}

    /** 在当前线程上跑完;{@code cancelled} 在每展开一个节点前问一次。 */
    static SearchResult run(Search search, BooleanSupplier cancelled) {
        if (!search.model().spec().changes()) {
            return AStar.run(search, cancelled);
        }
        Estimate measured = AStar.measure(search);
        SearchResult unchanged = AStar.run(search.withoutChanges(NODES), measured, cancelled);
        if (unchanged.reached()) {
            return unchanged.asUnchanged();
        }
        return AStar.run(search, measured, cancelled).afterUnchanged(unchanged);
    }
}
