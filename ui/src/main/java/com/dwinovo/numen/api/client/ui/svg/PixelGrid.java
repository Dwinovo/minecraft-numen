package com.dwinovo.numen.api.client.ui.svg;

/**
 * 把形的边归到物理像素的边界上。Numen 的界面缩放是小数(2.25、2.5、2.75),整单位的坐标换成像素多半落在两个像素之间;
 * 按整像素烘好的东西(圆角、图标)贴在那样的位置上,一个贴图像素摊到相邻两个物理像素上,弧线就比旁边的直线虚。
 * 所以画之前先归整,贴图一个像素对一个物理像素。
 *
 * <p>归法照浏览器在小数缩放下的做法:
 * <ul>
 *   <li>长方形的每条边各自归到最近的像素边界。同一个坐标永远归到同一条边界,所以两个形共用的边归整以后还是共用的,
 *       差着整数个像素的两条边归整以后还差那么多(框与框里的线、分段钮的块与格线靠的就是这个)。
 *       代价是同样大的形摆在不同位置,可能差一个像素。</li>
 *   <li>方的东西(圆、头像、图标)先把边长归成整像素,再按中心摆:方的还是方的,圆的还是圆的。</li>
 * </ul>
 * 正好落在像素正中间的边归到前一条边界,并留一点余量({@link #TIE}):同一个坐标两次算出来差一丁点,也不会一个往前一个往后。
 *
 * <p>位姿带旋转,或者此刻的缩放不是贴图烘的那个倍数(整块在放大缩小的那几帧),贴图本来就对不上像素,不归整({@link #aligned})。
 *
 * <p>一个画布一份,每次画之前 {@link #pose} 再 {@link #rect} 或 {@link #square},结果从 {@link #left} 那几个方法取;不为每次绘制新建对象。
 */
public final class PixelGrid {

    /** 离像素正中间这么近(物理像素)都算"正好在中间"。 */
    static final double TIE = 0.01;

    private double sx, sy, tx, ty;
    private boolean aligned;
    private int x0, y0, x1, y1;

    /**
     * 此刻的位姿:一个绘制单位横竖各占 {@code sx}、{@code sy} 个物理像素,原点在物理像素 {@code (tx, ty)};
     * {@code upright} 是位姿没有旋转;{@code baked} 是贴图烘的时候一个单位占的像素数。
     */
    public void pose(double sx, double sy, double tx, double ty, boolean upright, float baked) {
        this.sx = sx;
        this.sy = sy;
        this.tx = tx;
        this.ty = ty;
        this.aligned = upright && Math.abs(sx - baked) <= 1e-3 * baked && Math.abs(sy - baked) <= 1e-3 * baked;
    }

    /** 此刻归不归整:位姿是正的,缩放就是贴图烘的那个倍数。 */
    public boolean aligned() {
        return aligned;
    }

    /**
     * 归整一个矩形(绘制单位)。宽高相等的算方的,按中心摆;别的四条边各归各的。归完没有一个像素大就返回假(不用画)。
     */
    public boolean rect(float x, float y, float w, float h) {
        if (Math.abs(w - h) < 1e-3f) {
            square(x, y, w, span(w * sx));
        } else {
            x0 = edge(x * sx + tx);
            x1 = edge((x + (double) w) * sx + tx);
            y0 = edge(y * sy + ty);
            y1 = edge((y + (double) h) * sy + ty);
        }
        return x1 > x0 && y1 > y0;
    }

    /** 归整一个方的东西:左上角在 {@code (x, y)}、边长 {@code size}(绘制单位),归成边长 {@code px} 个像素,中心不动。 */
    public void square(float x, float y, float size, int px) {
        x0 = edge((x + size / 2.0) * sx + tx - px / 2.0);
        y0 = edge((y + size / 2.0) * sy + ty - px / 2.0);
        x1 = x0 + px;
        y1 = y0 + px;
    }

    /** 归好的矩形的四条边,换回绘制单位。 */
    public float left() {
        return (float) ((x0 - tx) / sx);
    }

    public float top() {
        return (float) ((y0 - ty) / sy);
    }

    public float right() {
        return (float) ((x1 - tx) / sx);
    }

    public float bottom() {
        return (float) ((y1 - ty) / sy);
    }

    /** 归好的矩形宽、高多少个物理像素。 */
    public int widthPx() {
        return x1 - x0;
    }

    public int heightPx() {
        return y1 - y0;
    }

    /** 一段长度(物理像素,可以是小数)归成整像素:四舍五入,正好一半的进一。 */
    public static int span(double px) {
        return (int) Math.floor(px + 0.5 + TIE);
    }

    /** 一条边(物理像素的坐标)归到哪条像素边界:最近的那条,正好在两条中间的归前一条。 */
    static int edge(double px) {
        return (int) Math.ceil(px - 0.5 - TIE);
    }
}
