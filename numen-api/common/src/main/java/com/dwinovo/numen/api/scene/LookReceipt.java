package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.sdk.Positions;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 工具 {@code Look} 交回的几行字,一行一件事:图以什么为中心、相机朝哪;拍了多大;剖掉了什么;谁在画面里;谁在画面里但没标代号;谁被方块挡住;
 * 什么没画出来。后五行没有内容时不写。图上的小字模型不一定读得准,所以画面里有谁在字里再列一遍。
 */
public final class LookReceipt {

    private LookReceipt() {}

    public static String of(SceneRequest request, Shot shot) {
        List<String> lines = new ArrayList<>();
        lines.add("Picture: " + request.view().wire() + " view of " + centre(request) + ", camera looking " + shot.facing() + ".");
        lines.add("Shown: " + shot.sizeX() + "x" + shot.sizeY() + "x" + shot.sizeZ() + " blocks around the centre.");
        if (!shot.cutAway().isEmpty()) {
            lines.add("Cut away: " + shot.cutAway() + ".");
        }
        if (!shot.inFrame().isEmpty()) {
            lines.add("In frame: " + listed(shot.inFrame()) + ".");
        }
        if (!shot.unlabelled().isEmpty()) {
            lines.add("In frame without a label (too crowded to mark): " + listed(shot.unlabelled())
                    + ". A smaller range, or one of them as target, shows them apart.");
        }
        if (!shot.hidden().isEmpty()) {
            lines.add("Hidden behind blocks: " + listed(shot.hidden()) + ".");
        }
        List<String> notDrawn = notDrawn(shot);
        if (!notDrawn.isEmpty()) {
            lines.add("Not drawn: " + String.join("; ", notDrawn) + ".");
        }
        return String.join("\n", lines);
    }

    /** 图的中心写成什么:没有目标是 {@code you},实体是它的代号,一格是 {@link Positions} 的写法。 */
    private static String centre(SceneRequest request) {
        return request.target().map(target -> switch (target) {
            case SceneRequest.Target.Entity entity -> entity.label();
            case SceneRequest.Target.Cell cell -> Positions.literal(new BlockPos(cell.x(), cell.y(), cell.z()));
        }).orElse("you");
    }

    private static String listed(List<Shot.Seen> seen) {
        return seen.stream().map(LookReceipt::seen).collect(Collectors.joining(", "));
    }

    private static String seen(Shot.Seen one) {
        if (one.you()) {
            return "you (" + one.id() + ")";
        }
        return one.name().isBlank() ? one.id() : one.id() + " " + one.name();
    }

    private static List<String> notDrawn(Shot shot) {
        List<String> out = new ArrayList<>();
        if (!shot.entitiesNotDrawn().isEmpty()) {
            int count = shot.entitiesNotDrawn().size();
            out.add(count + (count == 1 ? " entity" : " entities") + " could not be drawn ("
                    + String.join(", ", shot.entitiesNotDrawn()) + ")");
        }
        if (!shot.blockEntitiesNotDrawn().isEmpty()) {
            int count = shot.blockEntitiesNotDrawn().size();
            out.add(count + (count == 1 ? " block entity" : " block entities") + " could not be drawn ("
                    + String.join(", ", shot.blockEntitiesNotDrawn()) + ")");
        }
        if (shot.entitiesLeftOut() > 0) {
            out.add(shot.entitiesLeftOut() + " more " + (shot.entitiesLeftOut() == 1 ? "entity was" : "entities were")
                    + " left out (too many)");
        }
        if (shot.partlyUnloaded()) {
            out.add("part of this area is not loaded");
        }
        return out;
    }
}
