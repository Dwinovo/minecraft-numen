package com.dwinovo.numen.api.client.screen.chat;

import java.util.UUID;

/**
 * 主人在资料面板上对她这个人做的事:改她、给她的一项设置挑一样、动她的记忆与定时、删掉她。每一件开哪张卡、哪张菜单、
 * 要不要先确认是屏幕的事,面板只说点了哪一件。
 */
public interface HerActions {
    /** 她的编辑页。 */
    void edit(UUID her);

    /** 她的一项设置(插件声明的,从几样里挑一样):贴着 {@code (x, y)} 开出那几样。 */
    void option(UUID her, String option, int x, int y);

    /** 开她的一条记忆;{@code name} 为 null = 新写一条。 */
    void note(UUID her, String name);

    /** 开她的一条定时;{@code id} 为 null = 新定一条。 */
    void schedule(UUID her, String id);

    /** 把她的记忆整份存成文件。 */
    void exportMemory(UUID her);

    /** 清空她的记忆(先过确认)。 */
    void wipe(UUID her);

    /** 删掉她(先过确认)。 */
    void dismiss(UUID her);
}
