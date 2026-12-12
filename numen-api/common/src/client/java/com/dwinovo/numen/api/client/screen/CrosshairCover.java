package com.dwinovo.numen.api.client.screen;

/**
 * 压在准星上、面又透得出底下的屏幕:准星会在它的面上留一个影子。画准星的那一处每帧来问开着的这一屏({@code MixinGuiCrosshair}),
 * 准星此刻还画几成。
 */
public interface CrosshairCover {

    /** 准星此刻画几成:1 照常,0 不画。 */
    float crosshairAlpha();
}
