package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneBoundary;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.common.ForgeHooks;
import java.util.function.Function;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
abstract class PlayerTeleportMixin {
    @Shadow protected abstract PortalInfo findDimensionEntryPoint(ServerLevel destination);
    @Unique private PortalInfo zonejs$portal;

    // 先让 Forge 审核维度变更。在发出重生包和移除玩家前检查真正的落点，只计算一次。
    @Redirect(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",
            remap = false, at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/ForgeHooks;onTravelToDimension(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;)Z"))
    private boolean zonejs$dimension(Entity entity, ResourceKey<Level> key, ServerLevel level, ITeleporter teleporter) {
        if (!ForgeHooks.onTravelToDimension(entity, key)) return false;
        var player = (ServerPlayer) entity;
        if (player.level().dimension() == Level.END && key == Level.OVERWORLD && teleporter.isVanilla()) {
            var respawn = level.getServer().getLevel(player.getRespawnDimension());
            var bed = player.getRespawnPosition();
            if (respawn != null && bed != null) {
                var safe = Player.findRespawnPositionAndUseSpawnBlock(respawn, bed, player.getRespawnAngle(),
                        player.isRespawnForced(), true).orElse(null);
                if (safe != null) return !ZoneBoundary.teleport(player, respawn, safe.x, safe.y, safe.z, true);
            }
            var spawn = level.getSharedSpawnPos();
            return !ZoneBoundary.teleport(player, level, spawn.getX(), spawn.getY(), spawn.getZ(), true);
        }
        var info = teleporter.getPortalInfo(player, level, this::findDimensionEntryPoint);
        if (info == null || ZoneBoundary.teleport(player, level, info.pos.x, info.pos.y, info.pos.z, true)) return false;
        zonejs$portal = info;
        return true;
    }

    @Redirect(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",
            remap = false, at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/util/ITeleporter;getPortalInfo(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;Ljava/util/function/Function;)Lnet/minecraft/world/level/portal/PortalInfo;"))
    private PortalInfo zonejs$destination(ITeleporter teleporter, Entity player, ServerLevel level, Function<ServerLevel, PortalInfo> fallback) {
        var info = zonejs$portal;
        zonejs$portal = null;
        return info == null ? teleporter.getPortalInfo(player, level, fallback) : info;
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$local(double x, double y, double z, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.serverLevel(), x, y, z, true)) ci.cancel();
    }

    @Inject(method = "teleportRelative(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$relative(double dx, double dy, double dz, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.serverLevel(),
                player.getX() + dx, player.getY() + dy, player.getZ() + dz, true)) ci.cancel();
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"), cancellable = true)
    private void zonejs$command(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relative,
                                float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, level, x, y, z, true)) cir.setReturnValue(false);
    }

    @Redirect(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V"))
    private void zonejs$commandTransfer(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        ZoneBoundary.checkedTeleport(player, () -> player.teleportTo(level, x, y, z, yaw, pitch));
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$direct(ServerLevel level, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, level, x, y, z, true)) ci.cancel();
    }
}
