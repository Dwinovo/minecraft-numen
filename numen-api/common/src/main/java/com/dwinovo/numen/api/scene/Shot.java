package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.agent.provider.Picture;

import java.util.List;

/**
 * 一张画好的图和写回执要的事实({@link LookReceipt}):图(已过收图的门)、相机朝哪的一句话、盒子三边、谁在画面里(标没标代号)、
 * 谁被方块挡住、什么没画出来。画图的一端({@link ScenePainter})交回,工具只转写成文字。
 *
 * @param picture              过了收图的门的图,PNG 或 JPEG
 * @param facing               相机朝哪的一句英文({@link SceneCamera#facing})
 * @param sizeX                盒子三边的格数
 * @param inFrame              画在画面里、没被挡住、图上标了代号的实体
 * @param unlabelled           画在画面里、没被挡住,但挤得代号没地方摆的实体
 * @param hidden               在画面范围内但被方块挡住的实体
 * @param entitiesNotDrawn     还原或画的时候抛了异常、跳过的实体,每只写它的类型 id
 * @param blockEntitiesNotDrawn 同上,方块实体
 * @param entitiesLeftOut      场景里没带的实体有几只(太多,只带了最近的)
 * @param partlyUnloaded       盒子里有没加载的区块
 */
public record Shot(Picture picture, String facing, int sizeX, int sizeY, int sizeZ, List<Seen> inFrame,
                   List<Seen> unlabelled, List<Seen> hidden, List<String> entitiesNotDrawn, List<String> blockEntitiesNotDrawn,
                   int entitiesLeftOut, boolean partlyUnloaded) {

    /**
     * 一只实体在回执里的样子。
     *
     * @param id   代号({@code 种类@短码})
     * @param name 叫什么,不知道是空串
     * @param you  它就是她自己
     */
    public record Seen(String id, String name, boolean you) {}
}
