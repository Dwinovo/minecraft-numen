package com.dwinovo.numen.plugins.minecraft.scan;

/**
 * 一次走完的覆盖账:一个半径里的 chunk 列实际读了几列、几列没加载被跳过,走满了没有、被什么截断。回答的话由调用方照它写——
 * 只有结果没有这本账,分不清"没有"是"那里没有"还是"那里没看"。
 *
 * @param columnsScanned  读过的 chunk 列
 * @param columnsUnloaded 没加载而跳过的列
 * @param columnsTotal    半径覆盖的全部列
 * @param sectionCapHit   {@link SectionWalk#MAX_SECTIONS} 节看满了
 * @param stoppedEarly    "最近的几个已被证明"提前收工(结果与走满一致)
 * @param collectCapHit   收集上限到了
 */
public record Coverage(int columnsScanned, int columnsUnloaded, int columnsTotal,
                       boolean sectionCapHit, boolean stoppedEarly, boolean collectCapHit) {

    /** Did the walk actually cover the whole requested sphere? */
    public boolean coveredEverything() {
        return !sectionCapHit && !stoppedEarly && !collectCapHit && columnsUnloaded == 0;
    }

    /**
     * 节数上限截断了这次搜索时,给模型的那句话:看了离中心最近的几列、为什么停;没截断为 null。
     * 看世界的工具都用这一句,同一种截断不说成两种样子。
     */
    public String sectionCapNote() {
        if (!sectionCapHit) {
            return null;
        }
        return "one search reads at most " + SectionWalk.MAX_SECTIONS + " chunk sections; it stopped after "
                + columnsScanned + "/" + columnsTotal + " chunk columns — what came back is the area "
                + "nearest the center, the rest was not looked at; search a smaller radius or from "
                + "nearer the spot";
    }
}
