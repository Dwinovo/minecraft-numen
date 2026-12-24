package com.dwinovo.numen.api.plugin;

import com.dwinovo.numen.api.platform.Services;

/**
 * 一个联动的目标模组:它的 id,和联动从它的哪个版本起接得上。
 *
 * <p>别的模组的接口随它自己的版本变,联动用到的某个方法老版本里可能还没有。所以每个联动写明最低版本,低于它就整个不接
 * (不是接上了、用到那个方法时才报错),原因写在插件界面与日志里;游戏照常启动,别的联动不受影响。只写下限:以后的版本还没出,
 * 没有依据说它不行。
 *
 * <p>装没装、版本够不够都问平台({@link Services#platform()}),版本号怎么比大小是加载器的事,这里不自己解析。
 *
 * @param id         目标模组的 id
 * @param minVersion 接得上的最低版本,目标模组自己的版本号;空串是任何版本
 */
public record TargetMod(String id, String minVersion) {

    /** 这台机器上的目标模组接不接得上。 */
    public enum Fit {
        /** 没装。 */
        ABSENT,
        /** 装了,版本低于 {@link TargetMod#minVersion}。 */
        TOO_OLD,
        /** 装了,版本够。 */
        FITS
    }

    /** 任何版本都接的目标模组。 */
    public static TargetMod anyVersion(String id) {
        return new TargetMod(id, "");
    }

    /** 这台机器上装着的那份接不接得上。 */
    public Fit fit() {
        var platform = Services.platform();
        if (!platform.isModLoaded(id)) {
            return Fit.ABSENT;
        }
        return minVersion.isEmpty() || platform.modAtLeast(id, minVersion) ? Fit.FITS : Fit.TOO_OLD;
    }

    /** 给模型与日志看的说法:{@code jei 19.9.0.120 or newer};任何版本都行的只有 id。 */
    public String wanted() {
        return minVersion.isEmpty() ? id : id + " " + minVersion + " or newer";
    }
}
