package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * 服务端答一次场景请求:认她的身体与目标、定盒子的中心、读成 {@link Scene}、编码。拍不了的说明为什么({@link SceneReply.Refused}),
 * 句子写给她读。答出了场景的这一刻,她闲着就看一眼({@link CompanionTickDispatcher#glance}),图不等这个动作。
 *
 * <p>线程:服务端主线程。
 */
public final class SceneService {

    private SceneService() {}

    public static SceneReply answer(MinecraftServer server, UUID companion, SceneRequest request) {
        NumenPlayer her = NumenPlayer.findByUuid(server, companion);
        if (her == null) {
            return new SceneReply.Refused("you have no body in the world right now, so there is nothing around you to look at");
        }
        ServerPlayer owner = her.resolveOwnerPlayer();
        if (owner == null) {
            return new SceneReply.Refused("your owner is not in the world, so the picture would have nobody to show it to");
        }
        ServerLevel level = her.serverLevel();

        Entity targetEntity = null;
        BlockPos targetCell = null;
        String what = "";
        SceneRequest.Target target = request.target().orElse(null);
        if (target instanceof SceneRequest.Target.Entity named) {
            what = named.label();
            var selected = EntityLabel.find(level, named.label());
            if (selected instanceof EntityLabel.Match.Found<Entity> found) {
                targetEntity = found.entity();
            } else if (selected instanceof EntityLabel.Match.None<Entity>) {
                return new SceneReply.Refused("no " + named.label() + " nearby");
            } else if (selected instanceof EntityLabel.Match.Ambiguous<Entity> clash) {
                return new SceneReply.Refused(EntityRef.clashed(named.label(), clash.candidates()));
            
            }
        } else if (target instanceof SceneRequest.Target.Cell cell) {
            targetCell = new BlockPos(cell.x(), cell.y(), cell.z());
            what = cell.x() + " " + cell.y() + " " + cell.z();
            if (level.getChunkSource().getChunkNow(targetCell.getX() >> 4, targetCell.getZ() >> 4) == null) {
                return new SceneReply.Refused("the chunk of " + what + " is not loaded, so there is nothing to look at there");
            }
        }
        BlockPos looked = targetEntity != null ? targetEntity.blockPosition() : targetCell;

        BlockPos center = her.blockPosition();
        if (request.view() == SceneRequest.View.EYES) {
            int away = looked == null ? 0 : Math.max(Math.abs(looked.getX() - center.getX()),
                    Math.max(Math.abs(looked.getY() - center.getY()), Math.abs(looked.getZ() - center.getZ())));
            if (away > request.range()) {
                return new SceneReply.Refused(what + " is " + away + " blocks away, beyond the range "
                        + request.range() + " around your eyes: raise range (at most " + SceneRequest.MAX_RANGE
                        + ") or use the behind or above view");
            }
        } else if (looked != null) {
            center = looked;
        }

        BoundingBox box = SceneReader.box(level, center, request.range()).orElse(null);
        if (box == null) {
            return new SceneReply.Refused("y " + center.getY() + " is outside the height of this world, so there is nothing to look at there");
        }
        Scene.Focus focus = targetEntity != null ? new Scene.Focus.OnEntity(targetEntity.getId())
                : targetCell != null ? new Scene.Focus.OnCell(targetCell) : new Scene.Focus.None();
        long start = System.nanoTime();
        Scene scene = SceneReader.read(level, owner, her, box, center, focus);
        long read = System.nanoTime();
        String encoded = Scene.encode(scene, level.registryAccess());
        // 这两段都占着服务端主线程;客户端画图的耗时在它那边的 [numen-look] 一行里
        Constants.LOG.info("[numen-scene] box {}x{}x{} for {}: reading {} ms, encoding {} ms, {} characters", scene.sizeX(),
                scene.sizeY(), scene.sizeZ(), her.getGameProfile().getName(), (read - start) / 1_000_000,
                (System.nanoTime() - read) / 1_000_000, encoded.length());

        SceneReply reply = SceneReply.fitting(encoded);
        if (reply instanceof SceneReply.Delivered) {
            CompanionTickDispatcher.glance(her, targetEntity != null ? targetEntity.getBoundingBox().getCenter()
                    : targetCell != null ? Vec3.atCenterOf(targetCell) : null);
        }
        return reply;
    }
}
