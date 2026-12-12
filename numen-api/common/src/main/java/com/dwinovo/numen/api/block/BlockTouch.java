package com.dwinovo.numen.api.block;

import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * "身体碰到这种方块会怎样"的一个回答者:只说它认得的那些方块状态,各有哪几条事实({@link Touch})。你的模组的方块伤身、触发、
 * 一踩就坏,而它没有继承原版对应的类,寻路就认不出来——登记在这里。原版那一张名单由 Numen 从同一扇门登记。
 *
 * <pre>{@code
 * numen.answer(Questions.BLOCK_TOUCH, "my_spikes", state ->
 *         state.is(MyBlocks.SPIKES.get()) ? EnumSet.of(Touch.HURTS) : null);
 * }</pre>
 *
 * <p>规矩:
 * <ul>
 *   <li>只说事实,不说"不许踩":绕不绕、能不能走由问的一方按自己的规格判。</li>
 *   <li>回答只看方块状态,不看世界、不看位置,同一个状态每次都答一样的。</li>
 *   <li>任何线程都可能来问(寻路的搜索在后台线程上),别碰世界,别做慢事。</li>
 *   <li>问的一方按状态记住答案,不是每格都问;登记或撤回回答者之后它会重问({@link Touches#revision})。</li>
 *   <li>一圈回答取并集:你能添,不能收回别人说的。</li>
 *   <li>抛了异常只丢你这一条、记进日志(点你的名字)。</li>
 * </ul>
 */
@FunctionalInterface
public interface BlockTouch {

    /**
     * @return 这个状态的方块各有哪几条事实;不认得、没有为 null 或空
     */
    Set<Touch> touches(BlockState state);
}
