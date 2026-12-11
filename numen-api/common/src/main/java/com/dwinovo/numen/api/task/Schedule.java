package com.dwinovo.numen.api.task;

/**
 * 主人给她定的一条定时:一句话加一个间隔。到点等于主人说了这句话。服务端存在 {@link Timers} 里,经座位交给主人的客户端画在面板上,
 * 面板的取值范围也认这里的常量:两端共用这一处。
 *
 * <p>一条定时每响一次就是一次模型调用,所以每只同伴的条数有上限、间隔有下限。
 *
 * @param id    这条的号,面板按它改、删
 * @param words 到点对她说的话
 * @param every 间隔,游戏刻
 * @param due   下次到点的主世界游戏刻(绝对值)
 */
public record Schedule(String id, String words, long every, long due) {

    /** 每只同伴最多几条;与她自己的表({@link Timers#MAX_PER_COMPANION})同一量级。 */
    public static final int MAX = 8;
    /** 最短间隔:一个游戏小时(1000 刻,现实 50 秒)。 */
    public static final long MIN_EVERY_TICKS = 1000L;
    /** 一个游戏日(24000 刻,现实 20 分钟)。 */
    public static final long DAY_TICKS = 24000L;
    /** 最长间隔:一百个游戏日,够"每天一次""每周一次",再长没有意义,也挡住乘法溢出。 */
    public static final long MAX_EVERY_TICKS = 100 * DAY_TICKS;
    /** 一句话最长多少字。 */
    public static final int MAX_TEXT = 500;
}
