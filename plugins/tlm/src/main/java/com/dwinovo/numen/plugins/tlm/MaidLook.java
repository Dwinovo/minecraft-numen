package com.dwinovo.numen.plugins.tlm;

import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

/**
 * 让同伴<b>随时</b>知道自己现在穿着谁:"这只实体怎么样"的一个回答者({@code Questions.ENTITY},每一轮都问)。
 *
 * <h2>为什么不能只靠工具返回值</h2>
 * {@code tlm wear} 的结果只在换装那一轮待在上下文里。下一轮她还记得,
 * 整理过记忆、或者重进游戏之后就不记得了——于是"你现在是管理员小企鹅"这件事
 * 会悄悄消失,她照旧用原来的调子说话。
 *
 * <p>每一轮现问、在服务端从身体上读她穿的模型(不看她在不在主人的视野里),而且一个字不进会话历史,所以换多少次都不会把上下文撑起来。
 */
public final class MaidLook {

    private MaidLook() {}

    public record Look(@Doc("The id of the Touhou Little Maid model it wears. The model covers the whole body, so any other "
            + "look (a YSM model, say) is hidden under it; tlm.take_off_model() takes it off.") String tlmModel,
                       @Doc("The name of that model.") String tlmModelName,
                       @Doc("What the author of the model says about the character; not there when they say nothing.")
                       Optional<String> tlmModelAbout) {}

    /** 她的外观的回答者:每一轮都问。 */
    static Describer<Entity> describer() {
        return Describer.<Entity, Look>of(NumenTlm.NAMESPACE, Look.class, MaidLook::look).everyTurn();
    }

    /** 穿着车万女仆的模型就说它是谁;没穿什么也不说。 */
    static Look look(NumenPlayer her, Entity entity) {
        String id = Outfit.worn(entity);
        if (id == null) {
            return null;
        }
        String about = MaidCatalog.descOf(id);
        return new Look(id, MaidCatalog.nameOf(id), about.isEmpty() ? Optional.empty() : Optional.of(about));
    }
}
