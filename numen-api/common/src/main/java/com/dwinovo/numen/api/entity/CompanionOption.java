package com.dwinovo.numen.api.entity;

import java.util.List;

/**
 * 主人替一只同伴选的一项设置:插件声明"这件事她的身体怎么办"有哪几个选项,主人在她的设置里单选一个。
 * 名字与选项名都是语言键(给主人看的字走语言文件,由声明的插件自己的语言数据提供)。
 *
 * @param id       设置的标识,{@code <插件的名字空间>.<名字>},小写字母、数字、下划线;存档里按它记
 * @param nameKey  设置名的语言键
 * @param icon     她的设置里这一行前面的图标名(引擎图标集里的一枚)
 * @param choices  可选的几项,至少一项,顺序就是界面上的顺序
 * @param fallback 没选过时按哪一项,必须是 {@code choices} 里的一项的标识
 */
public record CompanionOption(String id, String nameKey, String icon, List<Choice> choices, String fallback) {

    /** 一个选项:标识(存档里记的)与选项名的语言键。 */
    public record Choice(String id, String nameKey) {}

    public CompanionOption {
        choices = List.copyOf(choices);
        if (!id.matches("[a-z][a-z0-9_]*\\.[a-z0-9_]+")) {
            throw new IllegalArgumentException("companion option id must be <namespace>.<name> in lower case: " + id);
        }
        if (choices.isEmpty() || choices.stream().noneMatch(c -> c.id().equals(fallback))) {
            throw new IllegalArgumentException("companion option " + id + " needs choices, and its default must be one of them");
        }
    }

    /** 这个标识是不是这项设置的一个选项。 */
    public boolean offers(String choiceId) {
        return choices.stream().anyMatch(c -> c.id().equals(choiceId));
    }
}
