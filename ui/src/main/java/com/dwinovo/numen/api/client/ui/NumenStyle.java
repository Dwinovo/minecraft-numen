package com.dwinovo.numen.api.client.ui;

/**
 * NumenUI 几何与效果令牌——设计令牌的另一半:色彩住 {@link NumenTheme},
 * 框/边距/控件高/行距/悬停效果住这里。改样式细节只动这一个文件。
 *
 * <h2>收录纪律</h2>
 * 只收"跨控件复用且承载设计意图"的值;单个组件自己的布局参数(列宽、
 * 特定偏移)留在组件里——全塞进来就成了另一种散落。
 *
 * <h2>提示该落在哪:三问定去处</h2>
 * <ol>
 *   <li><b>用户此刻的注意力在哪?</b> 事情发生在他正看着的面板里 → 页内胶囊
 *       (就地反馈,不转移焦点);发生在世界里、他可能没开面板 → HUD toast。
 *       toast 是最强的打断,用得越省越值钱。</li>
 *   <li><b>需不需要留痕?</b> 看一眼就过去 → 胶囊/toast 自动消失;事后要查
 *       (出了什么错、为什么降级)→ 聊天框警示行——它是唯一同时满足"HUD 上
 *       就能看见"和"有历史可翻"的通道。</li>
 *   <li><b>要不要阻断?</b> 需要当场决定 → 模态确认卡;只是告知 → 绝不阻断。</li>
 * </ol>
 * 由此得五种去处:字段内联红字(这个框填错了)、页内胶囊(面板内操作的结果)、
 * 聊天框警示行(面板发起、世界里生效、值得留痕)、HUD toast(纯世界事件)、
 * 模态确认卡(危险且不可逆)。
 *
 * <p>红黄之分看<b>操作有没有发生</b>,不看事情严不严重:操作被挡住(名字
 * 不合规/库为空/重名)是 error;操作成功但有降级(皮肤没借到/声线失效)是
 * warning;没有降级的预期路径(非正版名本就没皮肤可借)保持静默。
 */
public final class NumenStyle {

    private NumenStyle() {}

    // ---- 尺寸与间距 ----
    /** 标准控件高(输入框/下拉——STT 字段同高)。 */
    public static final int CONTROL_H = 18;
    /** 表单行距(标签+控件一组的纵向步进)。 */
    public static final int ROW_PITCH = 23;
    /** 标签到其控件的间距。 */
    public static final int LABEL_PITCH = 10;
    /** 容器内边距。 */
    public static final int PAD = 6;
    /** 输入框文字内缩。 */
    public static final int FIELD_PAD = 4;
    /** 下拉弹层的一行比一行字的行高多出多少(字在行里的位置问 {@link #textTop})。 */
    public static final int ROW_TEXT_PAD = 4;
    /** 滚动拇指宽。 */
    public static final int SCROLLBAR_W = 2;
    /** 下拉弹层行数上限(视口再小也另有保底)。 */
    public static final int POPUP_MAX_ROWS = 8;

    // ---- 分区版式 ----
    /**
     * 分区的抬头行与收尾行都与控件同高:标题、开关在行内垂直居中,按钮与行等高、贴行的边。
     * 各分区只按这几个口子排,不各自手写偏移——方角下差一两个像素都看得出来。
     */
    public static final int HEADER_H = CONTROL_H;
    /** 抬头行到正文的间距。 */
    public static final int HEADER_GAP = 4;

    /**
     * 一行字的墨迹有多高:原版的字从给它的 y 往下画,中文与带下行的小写占满 8 行(大写与数字是上面 7 行)。
     * 行高(画布的 {@code lineHeight})不是它:那是多行叠起来的步长,多出来的几行空在字的下面。
     */
    public static final int TEXT_INK = 8;

    /**
     * 一行字放进从 {@code y} 起、高 {@code h} 的框里,垂直居中时画字的 y:墨迹那 8 行像别的东西一样居中({@link #centerIn})。
     * 行、钮、输入框、徽标——凡是"字在一个定了高的框里",都问这里,不写死偏移,也不拿行高去减。
     */
    public static int textTop(int y, int h) {
        return centerIn(y, h, TEXT_INK);
    }

    /**
     * {@code lines} 行字叠成一块(相邻两行的 y 差 {@code pitch}),整块放进从 {@code y} 起、高 {@code h} 的框里垂直居中时,
     * 第一行的 y;往下每行加 {@code pitch}。
     */
    public static int textTop(int y, int h, int lines, int pitch) {
        return centerIn(y, h, (lines - 1) * pitch + TEXT_INK);
    }

    /** 高 {@code itemH} 的东西放进从 {@code rowY} 起、高 {@code rowH} 的一行,垂直居中时的顶边。 */
    public static int centerIn(int rowY, int rowH, int itemH) {
        return rowY + (rowH - itemH) / 2;
    }

    /** 分区正文的顶边:抬头行下面。 */
    public static int bodyTop(int sectionY) {
        return sectionY + HEADER_H + HEADER_GAP;
    }

    /** 分区收尾行(保存之类的按钮)的顶边:贴分区底边。 */
    public static int footerTop(int sectionY, int sectionH) {
        return sectionY + sectionH - CONTROL_H;
    }

    // ---- 机器行(工具调用 / 思考过程)----
    /**
     * 过程不是对话:工具调用与思考过程要一眼能和"她说的话"分开,否则读者会
     * 把机器旁白当成模型的输出。视觉语言取"引用块"那一套——左缘一条竖线 +
     * 极淡底,不用气泡的实底与描边。
     */
    public static final int TRACE_BAR_W = 2;
    /** 竖线到内容的呼吸;内容整体比气泡再缩进一点,层级更靠后。 */
    public static final int TRACE_INDENT = 7;

    /**
     * 圆角三档,照原型最后生效的那组:面板 6(见 {@code PageKit.PANEL_R}),浮起来的面(卡、菜单、弹层)5,
     * 控件与组(输入框、分组的框、分段钮)4,钮与行里的小块 3。
     */
    public static final float R_SURFACE = 5f;
    public static final float R_CONTROL = 4f;
    public static final float R_BUTTON = 3f;

    /**
     * 框:底色上一圈发丝线,控件那一档的圆角。输入框、下拉、小块的框都是它;聚焦、出错、悬停只换描边色。
     * 框样式的单一真源,屏幕层也经 {@code McDrawSurface} 画它,不自己拼。
     */
    public static void box(IDrawSurface s, int x, int y, int w, int h, int fill, int border) {
        s.roundRect(x, y, w, h, R_CONTROL, fill, border, s.hairline());
    }

    /**
     * 输入框的框(原型的 .field):没有底、一圈发丝线;聚焦进度 {@code k} 从 0 到 1 时描边从 {@code rest} 走到 {@code focus},
     * 外面再淡出一圈两倍发丝线宽的 {@code glow}(14%)。新旧两套页面的输入框都画它。
     */
    public static void fieldFrame(IDrawSurface s, int x, int y, int w, int h, int rest, int focus, int glow, float k) {
        float hp = s.hairline();
        if (k > 0.01f) {
            s.roundRect(x - 2 * hp, y - 2 * hp, w + 4 * hp, h + 4 * hp, R_CONTROL + 2 * hp, 0,
                    PanelPalette.fade(glow, 0.14f * k), 2 * hp);
        }
        s.roundRect(x, y, w, h, R_CONTROL, 0, mixColor(rest, focus, k), hp);
    }

    /** 一组行的框(原型的 .grp):没有底、一圈发丝线,控件那一档的圆角。 */
    public static void group(IDrawSurface s, int x, int y, int w, int h, int line) {
        s.roundRect(x, y, w, h, R_CONTROL, 0, line, s.hairline());
    }

    /**
     * 组里一行的底与它顶上那道线(原型的 .li 在 .grp 里),都画在组框那一圈线的里面:左右让开框线;挨着框顶边的行让开顶线、
     * 挨着底边的让开底线,那一侧的两个角跟着框圆;不挨顶边的行顶上一道发丝线,底从线下面起。{@code fill} 透明就只有线。
     * 框、线、底互不相叠:它们都是半透明的墨,叠着的地方会深一块。
     */
    public static void groupRow(IDrawSurface s, int x, int y, int w, int h, RowPlace place, int fill, int line) {
        float hp = s.hairline();
        if (!place.top()) s.roundRect(x + hp, y, w - 2 * hp, hp, 0f, line, 0, 0f);
        if ((fill >>> 24) == 0) return;
        float rt = place.top() ? R_CONTROL - hp : 0f, rb = place.bottom() ? R_CONTROL - hp : 0f;
        s.roundRect(x + hp, y + hp, w - 2 * hp, h - hp - (place.bottom() ? hp : 0f), rt, rt, rb, rb, fill, 0, 0f);
    }

    /** 浮起来的面(对话框的卡、右键菜单、下拉的弹层、选择面板):不透明的底、一圈发丝线,面那一档的圆角。 */
    public static void surface(IDrawSurface s, int x, int y, int w, int h, int fill, int border) {
        s.roundRect(x, y, w, h, R_SURFACE, fill, border, s.hairline());
    }

    // ---- 动效 ----
    /**
     * 动效政策(全库统一):指针反馈(悬停/按下)用 {@link #HOVER_MS} 短过渡;
     * 状态转换(开关滑块/胶囊与 toast 出入场)150~250ms 缓动。新组件照单执行,
     * 不许瞬时硬切也不许自创时长。
     */
    public static final int HOVER_MS = 100;

    /** 按帧推进悬停进度(线性,恰好 HOVER_MS 走满):返回夹紧后的新进度。 */
    public static float hoverStep(float current, boolean hovered, long dtMs) {
        float step = dtMs / (float) HOVER_MS;
        float next = current + (hovered ? step : -step);
        return Math.max(0f, Math.min(1f, next));
    }

    /** ARGB 逐通道线性混合(悬停过渡的取色器)。 */
    public static int mixColor(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * t) << 24)
                | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8)
                | (int) (ab + (bb - ab) * t);
    }

    // ---- 效果 ----
    /** 悬停提亮:各通道向 255 走的百分比(15% 在深蓝 accent 上几乎看不出——真机教训)。 */
    private static final int HOVER_BRIGHTEN_PCT = 22;

    /** 实色控件(accent/danger 底)的统一悬停提亮。 */
    public static int hoverBrighten(int argb) {
        int a = argb & 0xFF000000;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        r += (255 - r) * HOVER_BRIGHTEN_PCT / 100;
        g += (255 - g) * HOVER_BRIGHTEN_PCT / 100;
        b += (255 - b) * HOVER_BRIGHTEN_PCT / 100;
        return a | (r << 16) | (g << 8) | b;
    }
}
