package com.dwinovo.numen.api.scene;

import java.util.concurrent.CompletableFuture;

/**
 * 照一份场景画一张图。引擎只认这个口,不认识渲染:有渲染器的一端(主人的客户端)实现并登记 {@code Look} 工具,
 * 没有的宿主(专用服务器、单测、评测)不登记,所以没有"没有画家"的分支。
 */
public interface ScenePainter {

    /**
     * 画。
     *
     * @param encodedScene {@link Scene#encode} 编的场景
     * @param request      看什么、从哪看、拍多大(相机怎么摆由它定)
     * @return 画好的图与回执要的事实;画不成以失败收场
     */
    CompletableFuture<Shot> paint(String encodedScene, SceneRequest request);
}
