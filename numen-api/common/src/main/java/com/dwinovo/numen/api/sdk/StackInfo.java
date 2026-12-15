package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.describe.Subject;
import com.dwinovo.numen.api.entity.Stacks;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.Map;

/**
 * 她背包里的一种东西,脚本里的类 {@code Stack}:物品与组件都相同的各叠合成的一项。要她带着的一样东西的参数收下它就是这一种
 * ({@link StackRef} 认它的 {@code item} 与 {@code kind})。和一件新物品不一样的地方({@code Questions.ITEM} 问一圈得到的字段:
 * 附魔、里面装着什么)摊在同一层({@link #asked})。
 */
@Doc("One kind of item in your backpack: every stack with the same item and the same components, counted together. "
        + "What tells it apart from a new item of its id (enchantments, contents, a name) is a field of the same table; "
        + "a plain item has none.")
public record StackInfo(@Doc("The item id, minecraft:cobblestone.") String item,
                        @Doc("How many you carry of this kind, all its stacks together.") int count,
                        @Flatten @Asked(Subject.ITEM) Map<String, Object> asked,
                        @Doc("The mark of this kind. Where a function takes an item you carry, pass this whole entry "
                                + "instead of the item id to use exactly this kind.") String kind) {

    /**
     * 背包里的一种写成模型眼里的样子。
     *
     * @param kind       这一种
     * @param asked      关于它回答者们说的({@code StackLabel.answers}):字段名到值;没人说话是空表
     * @param registries 算这一种的记号({@link Stacks#code})用的注册表
     */
    public static StackInfo of(Stacks.Kind kind, Map<String, Object> asked, HolderLookup.Provider registries) {
        return new StackInfo(BuiltInRegistries.ITEM.getKey(kind.sample().getItem()).toString(), kind.count(),
                asked, Stacks.code(kind.sample(), registries));
    }
}
