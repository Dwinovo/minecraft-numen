package com.dwinovo.numen.api.client.ui;

/**
 * NumenUI 的画布契约——组件库与 Minecraft 渲染 API 之间的全部接口。
 *
 * <h2>为什么存在</h2>
 * MC 的 GUI API 逐代变动(GuiGraphicsExtractor 签名、scissor、渲染管线),而我们有
 * 十一个版本分支。组件库(布局/状态/主题/动画)只面向本接口编程、零 MC
 * import;折入一个版本分支 = 重写一个百行级的适配器实现,组件库与屏幕层
 * 原样拷贝。这是 platform.Services 的隔离哲学在 UI 上的同款。
 *
 * <h2>纪律</h2>
 * 方法保持最小集——每加一个方法,十一个分支各多一份移植成本。能用现有
 * 方法组合表达的,不进接口。
 *
 * <h2>形落在物理像素上</h2>
 * 界面缩放是小数,整单位的坐标换成像素多半落在两个像素之间。实现在画填充、圆角矩形与图标之前,把它们的边归到物理像素的
 * 边界上(归法见 {@code svg.PixelGrid}):同一个坐标归到同一条边界,宽高相等的形(圆、头像、图标)归整后仍然宽高相等。
 * 所以调用方照单位算位置就行;两个形要共用一条边,就给它们同一个坐标,或者差着整数道发丝线({@link #hairline})。
 * 字不归整。
 */
public interface IDrawSurface {

    /** 方角填充:选中底、分隔线、滚动条这些直上直下的东西。要圆角用 {@link #roundRect}。 */
    void fillRect(int x, int y, int w, int h, int argb);

    /** 竖直渐变的方角填充:顶边是 {@code topArgb}、底边是 {@code bottomArgb},中间线性过渡(滚动区边上的渐隐)。 */
    void fillGradient(int x, int y, int w, int h, int topArgb, int bottomArgb);

    /**
     * 圆角矩形:先填 {@code fillArgb},再沿边内侧描一圈 {@code strokeArgb}(宽 {@code strokeWidth} 个单位,
     * 小于一个物理像素的按一个物理像素画)。透明度为 0 的那一样不画。圆角在物理像素上画得平滑,
     * 位置与大小可以是小数(动画中的宽度不按单位跳,按物理像素走)。四个角各有自己的半径(左上、右上、右下、左下;气泡靠发话那侧的尾角比别的角小);
     * 半径过大时四个一起按比例收到放得下为止;半径为零的角就是直角,四角全零就是矩形,发丝线(一个物理像素宽的矩形)也画成它。
     */
    void roundRect(float x, float y, float w, float h, float topLeft, float topRight, float bottomRight, float bottomLeft,
                   int fillArgb, int strokeArgb, float strokeWidth);

    /** 四个角同一半径的圆角矩形。 */
    default void roundRect(float x, float y, float w, float h, float radius, int fillArgb, int strokeArgb,
                           float strokeWidth) {
        roundRect(x, y, w, h, radius, radius, radius, radius, fillArgb, strokeArgb, strokeWidth);
    }

    /**
     * 圆环上的一段:圆心 {@code (cx, cy)},内外半径 {@code inner}、{@code outer},从 {@code startDeg} 起顺时针张 {@code sweepDeg} 度
     * (0° 朝正右,90° 朝正下)。张满 360° 是整圈,内半径为 0 是实心的扇或圆。弧线在物理像素上画得平滑;整圈的落在物理像素上,
     * 一段的不归整(它多半在转)。
     */
    void ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb);

    /**
     * 矢量图标:{@code icon} 是图标文件的名字(资源目录里的 SVG,不带扩展名),在边长 {@code size} 的方格里画,
     * 按 {@code argb} 着色,绕图标中心转 {@code degrees} 度(箭头点开、转圈、收起开关翻面)。
     * 实现按实际物理像素栅格化并缓存,界面缩放变了再烘。
     */
    void drawIcon(String icon, float x, float y, float size, int argb, float degrees);

    /** 不转的图标。 */
    default void drawIcon(String icon, float x, float y, float size, int argb) {
        drawIcon(icon, x, y, size, argb, 0f);
    }

    /**
     * 立方体头:用 {@code skin} 的头与帽子层摆成六个面的立方体,边长 {@code size},左上角 {@code (x, y)},
     * 按 {@code pose} 转向、缩放、位移,{@code argb} 的透明度与着色乘在整颗头上。看不见的面不画。
     */
    void drawHead(HeadSkin skin, float x, float y, float size, HeadPose pose, int argb);

    /**
     * 画一行字:{@code y} 是墨迹的顶,字从这里往下占 {@link NumenStyle#TEXT_INK} 行。字要摆进一个定了高的框(行、钮、输入框、徽标)时,
     * {@code y} 问 {@link NumenStyle#textTop},不写死偏移。
     */
    void drawText(String text, int x, int y, int argb, boolean shadow);

    /** 文本像素宽(排版判据;实现应保证与 drawText 同一字体度量)。 */
    int textWidth(String text);

    /** 单行行高(含行距)。 */
    int lineHeight();

    /** 裁剪区入栈(嵌套裁剪取交集由实现或底层 API 保证)。 */
    void pushScissor(int x, int y, int w, int h);

    void popScissor();

    /**
     * 位姿进栈:之后的 {@link #translate}、{@link #scale} 作用到对应的 {@link #popPose} 为止。页的推入退出、弹层的缩放都走它,
     * 画的人照原来的坐标画。
     */
    void pushPose();

    /** 之后画的东西整体挪 {@code (dx, dy)}。 */
    void translate(float dx, float dy);

    /** 之后画的东西以当前原点为中心放大 {@code k} 倍。 */
    void scale(float k);

    void popPose();

    /**
     * 成组的不透明度(一整块东西一起淡):之后画的字、形状、图标、头都乘上 {@code factor},到对应的 {@link #popAlpha} 为止;
     * 嵌套时相乘。
     */
    void pushAlpha(float factor);

    void popAlpha();

    /** 发丝线的宽:一个物理像素合多少绘制单位。 */
    float hairline();
}
