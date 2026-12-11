package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.agent.tool.SkillTool;
import com.dwinovo.numen.api.library.LibraryKind;

import java.util.List;

/**
 * 她身上多选的那几种库:她挂着这种库里的哪几条,值是一张 id 的表({@link Bindings#mounted})。和单选的 {@link Slot} 一样记在她的绑定文件里;
 * 条目在主人的库里,她身上只有名单。再有一种(接进来的 MCP 服务器)是这里再添一项,不另起机制。
 *
 * <p>"没定过"(文件里没有这一项)与"定成空的"是两回事:没定过的,她的大脑起来时定为此刻库里的全部({@link LoopHost});定过的,
 * 之后装进库里的新条目不会自己挂上。
 */
public enum Mount {
    SKILLS("skills", SkillRegistry.KIND, "skills",
            "The skill list in your system prompt shows the ones you have now; read one with the " + SkillTool.NAME
                    + " tool when a task calls for it.");

    private final String wire;
    private final LibraryKind kind;
    private final String noun;
    private final String next;

    Mount(String wire, LibraryKind kind, String noun, String next) {
        this.wire = wire;
        this.kind = kind;
        this.noun = noun;
        this.next = next;
    }

    /** 绑定文件里、线上这一项叫什么。 */
    public String wire() {
        return wire;
    }

    /** 挂的条目住在哪一种库里。 */
    public LibraryKind kind() {
        return kind;
    }

    /**
     * 这种库是不是按同伴挂的:是的话,用不用一条只看挂没挂在她身上,没有玩家层的开关(库协议不收开关、行上不带 {@code enabled})。
     */
    public static boolean chosenPerCompanion(LibraryKind kind) {
        for (Mount mount : values()) {
            if (mount.kind.equals(kind)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 挂上、卸下之后告诉她的那句话(给模型读,英文):多了哪几个、少了哪几个,接下来怎么用。
     *
     * @param added   多了的,给她看的名字
     * @param removed 少了的
     */
    public String told(List<String> added, List<String> removed) {
        StringBuilder out = new StringBuilder("Your owner changed your ").append(noun).append('.');
        if (!added.isEmpty()) {
            out.append(" You now also have: ").append(String.join(", ", added)).append('.');
        }
        if (!removed.isEmpty()) {
            out.append(" You no longer have: ").append(String.join(", ", removed)).append('.');
        }
        return out.append(' ').append(next).toString();
    }
}
