package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.plugins.minecraft.init.InitTag;
import com.dwinovo.numen.plugins.minecraft.task.IdSuggest;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 工具入口共享的参数解析件:方块 id 与标签展开成方块集。物品 id 由 SDK 的值转换读。
 */
public final class ToolParse {

    /** 一个写错的方块名最多提示几个相近的名字。 */
    private static final int CLOSE_NAMES = 8;

    private ToolParse() {}

    /**
     * 方块 id 集:认不出的名字、air 跳过,保留输入顺序(消息里的"第一个目标"标签依赖顺序);一个也没认出来是错。
     *
     * <p><b>{@code #} 开头的条目是标签</b>,原样展开成它当下的全部成员——{@code #minecraft:beds}
     * 是"床这一类"而不是某一种颜色的床。这是原版自己的语法(标签文件的 {@code values} 里就用
     * 它引用别的标签),不是我们发明的写法,所以模型写出来的和它在数据包里见过的一致。
     *
     * <p>标签内容来自数据包,世界加载后才有,所以这里<b>每次调用现查</b>——{@code /reload}
     * 改了标签下一次就生效。
     *
     * @throws ApiError 一个也没认出来:说哪几个名字认不出,并列出名字里含这个词的标签与方块(标签在前)
     */
    public static Set<Block> parseBlocks(List<String> ids) {
        Set<Block> out = new LinkedHashSet<>();
        for (String raw : ids) {
            TagKey<Block> tag = InitTag.parseRef(Registries.BLOCK, raw);
            if (tag != null) {
                for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
                    Block b = holder.value();
                    if (b != Blocks.AIR) out.add(b);
                }
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) continue;
            Block b = BuiltInRegistries.BLOCK.getValue(id);
            if (b != null && b != Blocks.AIR) out.add(b);
        }
        if (out.isEmpty()) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "none of " + ids + " is a block id or a #tag of blocks"
                    + closeNames(ids), null);
        }
        return out;
    }

    /**
     * {@code ; close names: #minecraft:beds, minecraft:red_bed, …}:名字里含着写的那个词的标签在前、方块在后;哪个名字里都不含它时,
     * 取拼写最近的那个方块(写错一两个字母)。总共有限几个;一个都没有是空串。
     */
    private static String closeNames(List<String> ids) {
        List<String> tags = new ArrayList<>();
        List<String> blocks = new ArrayList<>();
        for (String raw : ids) {
            List<ResourceLocation> tagsHolding = IdSuggest.containing(
                    BuiltInRegistries.BLOCK.getTags().map(tag -> tag.key().location()), raw, CLOSE_NAMES);
            List<ResourceLocation> blocksHolding = IdSuggest.containing(
                    BuiltInRegistries.BLOCK.keySet().stream(), raw, CLOSE_NAMES);
            tagsHolding.forEach(tag -> tags.add(InitTag.TAG_PREFIX + tag));
            blocksHolding.forEach(id -> blocks.add(id.toString()));
            if (tagsHolding.isEmpty() && blocksHolding.isEmpty()) {
                String closest = IdSuggest.closest(BuiltInRegistries.BLOCK.keySet().stream(), raw);
                if (closest != null) {
                    blocks.add(closest);
                }
            }
        }
        List<String> shown = Stream.concat(tags.stream(), blocks.stream()).distinct().limit(CLOSE_NAMES).toList();
        return shown.isEmpty() ? "" : "; close names: " + String.join(", ", shown);
    }
}
