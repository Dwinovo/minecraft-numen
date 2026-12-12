package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.mixin.inject.EntityLevelInvoker;
import com.dwinovo.numen.api.scene.Scene;
import com.mojang.datafixers.util.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 按场景里每只实体带的那几个包,在假世界里把它还原成一只客户端实体。每一种包的处理都照原版 {@code ClientPacketListener} 对应的那个方法写,
 * 只是对象是假世界里的实体,不经网络、不放进任何世界的实体存储、不 tick。
 *
 * <p>一只实体还原中抛了异常,或是玩家却不在玩家列表里:跳过它、记一行 warn、计入"没画出来";这是这条路的边界(个别模组的实体在假世界里
 * 建不起来),不是兜底。
 */
final class SceneEntities {

    private SceneEntities() {}

    /**
     * 一只还原出来的实体、它在场景里的那一份数据(代号、名字、包),和它是不是她自己。
     */
    record Restored(Entity entity, Scene.Entity data, boolean you) {

        String id() {
            return data.id();
        }
    }

    /**
     * 还原的结果:建好的实体(同场景里的顺序),和没建出来的每一只的类型 id。
     */
    record Result(List<Restored> restored, List<String> failed) {}

    static Result restore(SceneLevel level, Scene scene, ClientPacketListener connection) {
        List<Restored> restored = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (Scene.Entity data : scene.entities()) {
            String kind = kindOf(data);
            try {
                Entity entity = add(level, connection, data);
                if (entity == null) {
                    Constants.LOG.warn("[numen-look] entity {} ({}) cannot be drawn here and is left out", data.id(), kind);
                    failed.add(kind);
                    continue;
                }
                restored.add(new Restored(entity, data, entity.getId() == scene.her().entityId()));
            } catch (Throwable broken) {
                Constants.LOG.warn("[numen-look] entity {} ({}) could not be rebuilt and is left out", data.id(), kind,
                        broken);
                failed.add(kind);
            }
        }
        // 乘客要在全部实体建完之后处理:找得到驮着的与被驮的两头
        for (Restored vehicle : List.copyOf(restored)) {
            for (Packet<? super ClientGamePacketListener> packet : vehicle.data().packets()) {
                if (packet instanceof ClientboundSetPassengersPacket passengers) {
                    try {
                        passengers(level, passengers);
                    } catch (Throwable broken) {
                        Constants.LOG.warn("[numen-look] passengers of entity {} could not be set and it is left out",
                                vehicle.id(), broken);
                        level.removeEntity(vehicle.entity());
                        restored.remove(vehicle);
                        failed.add(BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.entity().getType()).toString());
                    }
                }
            }
        }
        return new Result(restored, failed);
    }

    private static String kindOf(Scene.Entity data) {
        for (Packet<? super ClientGamePacketListener> packet : data.packets()) {
            if (packet instanceof ClientboundAddEntityPacket add) {
                return BuiltInRegistries.ENTITY_TYPE.getKey(add.getType()).toString();
            }
            if (packet instanceof ClientboundAddPlayerPacket) {
                return BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.PLAYER).toString();
            }
        }
        return "unknown";
    }

    /** 建一只、放进假世界、套上同步数据、装备与属性;建不出来(玩家不在玩家列表里、模组实体不肯建)是 null。 */
    private static Entity add(SceneLevel level, ClientPacketListener connection, Scene.Entity data) {
        Entity entity = null;
        boolean spawned = false;
        for (Packet<? super ClientGamePacketListener> packet : data.packets()) {
            if (packet instanceof ClientboundAddEntityPacket add) {
                entity = spawn(level, add);
                spawned = true;
                break;
            }
            if (packet instanceof ClientboundAddPlayerPacket add) {
                entity = spawn(level, connection, add);
                spawned = true;
                break;
            }
        }
        if (!spawned) {
            throw new IllegalStateException("the scene has no spawn packet for " + data.id());
        }
        if (entity == null) {
            return null;
        }
        // 不 tick,"上一刻"就是这一刻,免得插值出错位
        entity.setOldPosAndRot();
        // 这是我们自己的副本,代号由我们标,不画原版的名字牌
        entity.setCustomNameVisible(false);
        for (Packet<? super ClientGamePacketListener> packet : data.packets()) {
            if (packet instanceof ClientboundSetEntityDataPacket values) {
                entityData(entity, values);
            } else if (packet instanceof ClientboundSetEquipmentPacket equipment) {
                equipment(entity, equipment);
            } else if (packet instanceof ClientboundUpdateAttributesPacket attributes) {
                attributes(entity, attributes);
            } else if (packet instanceof ClientboundRotateHeadPacket head) {
                head(entity, head);
            } else {

            }
        }
        level.addEntity(entity);
        return entity;
    }

    /** 对 {@code handleAddEntity}:按类型造一只,套上出场包里的位置与朝向;这个类型造不出来是 null。 */
    private static Entity spawn(SceneLevel level, ClientboundAddEntityPacket add) {
        Entity entity = add.getType().create(level);
        if (entity != null) {
            entity.recreateFromPacket(add);
        }
        return entity;
    }

    /**
     * 对 {@code handleAddPlayer}(本版玩家有自己的出场包):用玩家列表里的档案造 {@code RemotePlayer}(它只收客户端的真世界,
     * 造出来后换到假世界),套上包里的位置与朝向;不在列表里造不了,是 null。
     */
    private static Entity spawn(SceneLevel level, ClientPacketListener connection, ClientboundAddPlayerPacket add) {
        PlayerInfo info = connection.getPlayerInfo(add.getPlayerId());
        if (info == null) {
            return null;
        }
        RemotePlayer player = new RemotePlayer(Minecraft.getInstance().level, info.getProfile());
        ((EntityLevelInvoker) player).numen$setLevel(level);
        player.setId(add.getEntityId());
        player.syncPacketPositionCodec(add.getX(), add.getY(), add.getZ());
        player.absMoveTo(add.getX(), add.getY(), add.getZ(), add.getyRot() * 360 / 256.0F, add.getxRot() * 360 / 256.0F);
        return player;
    }

    /** 对 {@code handleRotateHead}:原版分几刻转过去、身体随后跟上,这里不 tick,头与身体都直接到位。 */
    private static void head(Entity entity, ClientboundRotateHeadPacket packet) {
        if (entity instanceof LivingEntity living) {
            float yaw = packet.getYHeadRot() * 360 / 256.0F;
            living.yHeadRot = yaw;
            living.yHeadRotO = yaw;
            living.yBodyRot = yaw;
            living.yBodyRotO = yaw;
        }
    }

    /** 对 {@code handleSetEntityData}。 */
    private static void entityData(Entity entity, ClientboundSetEntityDataPacket packet) {
        entity.getEntityData().assignValues(packet.packedItems());
    }

    /** 对 {@code handleSetEquipment}。 */
    private static void equipment(Entity entity, ClientboundSetEquipmentPacket packet) {
        if (entity instanceof LivingEntity living) {
            for (Pair<EquipmentSlot, ItemStack> slot : packet.getSlots()) {
                living.setItemSlot(slot.getFirst(), slot.getSecond());
            }
        }
    }

    /** 对 {@code handleUpdateAttributes}。 */
    private static void attributes(Entity entity, ClientboundUpdateAttributesPacket packet) {
        if (!(entity instanceof LivingEntity living)) {
            throw new IllegalStateException("the scene updates attributes of a non-living entity " + entity);
        }
        AttributeMap map = living.getAttributes();
        for (ClientboundUpdateAttributesPacket.AttributeSnapshot snapshot : packet.getValues()) {
            AttributeInstance instance = map.getInstance(snapshot.getAttribute());
            if (instance == null) {
                Constants.LOG.warn("[numen-look] entity {} does not have attribute {}", entity, BuiltInRegistries.ATTRIBUTE.getKey(snapshot.getAttribute()));
                continue;
            }
            instance.setBaseValue(snapshot.getBase());
            instance.removeModifiers();
            snapshot.getModifiers().forEach(instance::addTransientModifier);
        }
    }

    /** 对 {@code handleSetEntityPassengersPacket}(去掉原版里只对本地玩家的提示)。 */
    private static void passengers(SceneLevel level, ClientboundSetPassengersPacket packet) {
        Entity vehicle = level.getEntity(packet.getVehicle());
        if (vehicle == null) {
            return;
        }
        vehicle.ejectPassengers();
        for (int id : packet.getPassengers()) {
            Entity passenger = level.getEntity(id);
            if (passenger != null) {
                passenger.startRiding(vehicle, true);
            }
        }
    }
}
