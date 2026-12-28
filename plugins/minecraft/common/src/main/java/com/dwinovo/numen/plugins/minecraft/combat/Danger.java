package com.dwinovo.numen.plugins.minecraft.combat;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.sdk.NearbyEntities;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;

/**
 * 「谁在逼她」的唯一判据:身体自己应对敌对生物的触发、一场应对里要打的与要躲的,都问这里。
 *
 * <h2>两个问题</h2>
 * <ul>
 *   <li><b>谁在追她</b>({@link #afterHer}):锁定了她,或原版记着最近打了她({@code getLastHurtByMob})。后者让远处的骷髅一箭射中她之后就算数,
 *       它不必走进击打距离。</li>
 *   <li><b>其中谁此刻是危险</b>({@link #dangersAmong}):追她的、权限层许她动手的,而且它已经进了自己的击打距离({@link Menace#tooClose}),
 *       或它就是刚打了她的那一只。追她却够不着也打不着她的(困在坑里的僵尸)不是危险,不会让一场应对一直开着。</li>
 * </ul>
 */
public final class Danger {

    /** 身边多远算数。 */
    public static final double RADIUS = NearbyEntities.RADIUS;

    private Danger() {}

    /** 这一只是不是在追她。 */
    public static boolean afterHer(Mob mob, LivingEntity her) {
        return mob.getTarget() == her || mob == her.getLastHurtByMob();
    }

    /**
     * 追她的、会打人的生物里,权限层许她动手的。远处刚打了她的那一只也在里面:原版直接记着它,不另设一个半径去够它。
     *
     * @param radius 除了刚打她的那一只,看多远
     */
    public static List<Mob> after(NumenPlayer her, double radius) {
        List<Mob> out = new ArrayList<>();
        for (Mob mob : hostilesAndLastAttacker(her, radius)) {
            if (afterHer(mob, her) && permitted(her, mob)) {
                out.add(mob);
            }
        }
        return out;
    }

    /** {@link #after} 里此刻是危险的那几只:刚打了她,或进了它自己的击打距离。 */
    public static List<Mob> dangersAmong(NumenPlayer her, List<Mob> after) {
        List<Mob> out = new ArrayList<>();
        for (Mob mob : after) {
            if (mob == her.getLastHurtByMob() || Menace.tooClose(mob, her)) {
                out.add(mob);
            }
        }
        return out;
    }

    /** 半径内活着的敌对生物,加上刚打了她的那一只(不论多远,活着、是敌对的才算)。 */
    public static List<Mob> hostilesAndLastAttacker(NumenPlayer her, double radius) {
        List<Mob> mobs = new ArrayList<>(Menace.hostilesAround(her, radius));
        if (her.getLastHurtByMob() instanceof Mob last && NearbyEntities.hostile(last) && last.isAlive() && !mobs.contains(last)) {
            mobs.add(last);
        }
        return mobs;
    }

    /** 本能开打也要过权限层:没有主人点头就不是一场能打的仗(要问的、不许的都不算)。 */
    private static boolean permitted(NumenPlayer her, Mob mob) {
        return Permission.judge(her, Action.attack(mob)).allowed();
    }
}
