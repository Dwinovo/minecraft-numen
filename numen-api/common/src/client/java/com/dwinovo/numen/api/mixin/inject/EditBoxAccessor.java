package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 读原版输入框选区的另一头。Numen 的输入框用一个真的 {@link EditBox} 管编辑(全选、Shift 加方向键、双击都在它那里),
 * 画面是自己的;要把选中的那一截画出来,得知道选区从哪到哪——光标有公开的读法,另一头({@code highlightPos})没有。
 * 只读,不改任何原版逻辑。
 */
@Mixin(EditBox.class)
public interface EditBoxAccessor {

    @Accessor("highlightPos")
    int numen$highlightPos();
}
