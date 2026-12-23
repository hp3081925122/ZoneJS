package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneBoundary;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PlayerMoveMixin {
    // 利用原版完成线程切换、非法坐标检查和速度检查后的落点，在移动前同步原坐标。
    @Inject(method = "handleMovePlayer", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private void zonejs$walk(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        var connection = (ServerGamePacketListenerImpl) (Object) this;
        var player = connection.player;
        if (ZoneBoundary.walk(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()))) {
            connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
            ci.cancel();
        }
    }

    @Inject(method = "handleMoveVehicle", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private void zonejs$vehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        var connection = (ServerGamePacketListenerImpl) (Object) this;
        var vehicle = connection.player.getRootVehicle();
        if (ZoneBoundary.vehicle(vehicle, packet.position().x(), packet.position().y(), packet.position().z())) {
            connection.send(ClientboundMoveVehiclePacket.fromEntity(vehicle));
            ci.cancel();
        }
    }
}
