package com.dwinovo.numen.api.client.ui.mc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 界面里图标的名字(资源目录 {@code assets/numen/icons/<名>.svg} 里的矢量图)与"直接贴一枚"的入口。
 *
 * <p>图标形状只有 SVG 文件这一个出处,新增图标只放一个文件。同一个形状在不同用处有不同的名字
 * (设置与齿轮、用户与人设),这里只是给用处起名,不是第二份形状。栅格化与着色见
 * {@link VectorTextures} 与 {@link McDrawSurface#drawIcon}:按实际物理像素烘成白色,画的时候着色,
 * 所以常态、悬停、置灰、危险各是一次着色。
 */
public final class Sprites {

    private Sprites() {}

    /** 旧页面里图标的边长:与一行文字差不多高,放进 18 的控件行里四周还留得下余量。 */
    public static final int SIZE = 12;

    public static final String COPY = "copy";
    public static final String REFRESH = "refresh";
    public static final String EDIT = "edit";
    public static final String DELETE = "trash";
    public static final String MIC = "mic";
    public static final String SEND = "up";
    public static final String STOP = "stop";
    /** 抬头右端的 ⋮(更多),以及它菜单里的查看资料、查看群资料、邀请。 */
    public static final String MORE = "more";
    public static final String USER = "person";
    public static final String USERS = "users";
    public static final String USER_PLUS = "user-plus";
    /** ☰ 菜单里的设置、夜间模式(现在是亮的给月亮,暗的给太阳)。 */
    public static final String SETTINGS = "gear";
    public static final String MOON = "moon";
    public static final String SUN = "sun";
    public static final String SEARCH = "search";
    /** 设置首页每个分区的图标:模型、工具扩展、外接大脑、技能、人设、声线、主题(语音输入用 MIC)。 */
    public static final String CPU = "cpu";
    public static final String PLUG = "plug";
    public static final String ROBOT = "robot";
    public static final String BOOK = "book";
    public static final String PERSONA = "person";
    public static final String VOLUME = "wave";
    public static final String BRUSH = "brush";
    /** 资料页:在哪、背包那一行(简介用 PERSONA,她记得的事用 BOOK)。 */
    public static final String MAP_PIN = "map-pin";
    public static final String BACKPACK = "backpack";
    /** 资料页的操作块:发消息。 */
    public static final String MESSAGE = "chat";
    /** 消息右键菜单里的引用回复。 */
    public static final String REPLY = "reply";
    /** 输入行左边那一格:附图。 */
    public static final String IMAGE = "image";
    /** 左栏行的右键菜单:置顶(置顶的行右端也挂这枚)、标为已读。 */
    public static final String PIN = "pin";
    public static final String READ = "read";
    /** 群成员右键菜单里的移出。 */
    public static final String USER_X = "user-x";
    /** 左栏顶上的 ☰(设置)与设置页抬头的 ←(回到对话)。 */
    public static final String MENU = "menu";
    public static final String BACK = "left";
    /** 置顶条展开后目标那一行的旗子。 */
    public static final String FLAG = "flag";
    /** 会话分组:左栏行菜单里的"加入分组…"、分组菜单里的新建分组。 */
    public static final String FOLDER = "folder";
    public static final String FOLDER_PLUS = "folder-plus";
    /** 勾:分组菜单里已经在的那个分组前、设置条目库里当前同伴在用的那条行尾(强调色),右键菜单里"给她用"也是它。 */
    public static final String CHECK = "check";
    /** 征询的"说一句再拒绝":输入框上方那条提示栏的图标。 */
    public static final String CANCEL = "x";
    /** 滚动提示的箭头:上面还有、下面还有,左栏、查找栏、"回到最新"钮共用。 */
    public static final String CHEVRON_UP = "chevron-up";
    public static final String CHEVRON_DOWN = "down";
    /** 箭头占的版面:宽 11、高 6;箭头本身画在居中的 {@link #SIZE} 方格里。 */
    public static final int CHEVRON_W = 11;
    public static final int CHEVRON_H = 6;

    /** 贴在 {@code w × h} 的版面正中(版面比图标小也行,图标画在 {@link #SIZE} 的方格里,超出版面的是留白)。 */
    public static void drawCentered(GuiGraphicsExtractor g, String icon, int x, int y, int w, int h, int argb) {
        draw(g, icon, x + (w - SIZE) / 2, y + (h - SIZE) / 2, SIZE, argb);
    }

    /** 直接贴一枚(不在控件里的那些,比如头部名字旁的改与删)。{@code argb} 是着的色。 */
    public static void draw(GuiGraphicsExtractor g, String icon, int x, int y, int size, int argb) {
        new McDrawSurface(g, Minecraft.getInstance().font).drawIcon(icon, x, y, size, argb);
    }
}
