package com.hp.zonejs;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

import java.util.HashSet;
import java.util.Set;

@EventBusSubscriber(modid = "zonejs")
public final class ZoneBoundary {
    private static final Set<ServerPlayer> INSIDE_CALLBACK = new HashSet<>();

    public static boolean walk(ServerPlayer player, double x, double y, double z) {
        return blocked(player, player.serverLevel(), BlockPos.containing(x, y, z), false, true);
    }

    public static boolean vehicle(Entity vehicle, double x, double y, double z) {
        double dx = x - vehicle.getX(), dy = y - vehicle.getY(), dz = z - vehicle.getZ();
        return vehicle.getPassengersAndSelf().anyMatch(entity -> entity instanceof ServerPlayer player
                && walk(player, player.getX() + dx, player.getY() + dy, player.getZ() + dz));
    }

    public static boolean teleport(ServerPlayer player, ServerLevel destination, double x, double y, double z, boolean callbacks) {
        return blocked(player, destination, BlockPos.containing(x, y, z), true, callbacks);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void pearl(EntityTeleportEvent.EnderPearl event) {
        // 珍珠着陆后仍会伤害玩家，静态规则须在原版结算前拒绝，回调交给实际传送入口。
        if (event.getPearlEntity().level() instanceof ServerLevel level && teleport(event.getPlayer(), level,
                event.getTargetX(), event.getTargetY(), event.getTargetZ(), false)) event.setCanceled(true);
    }

    private static boolean blocked(ServerPlayer player, ServerLevel destination, BlockPos to, boolean teleport, boolean callbacks) {
        var origin = player.serverLevel();
        var from = player.blockPosition();
        if ((origin == destination && from.equals(to)) || !player.isAddedToLevel()
                || player.getTags().contains("zonejs_bypass") || !origin.getServer().isSameThread()) return false;
        var oldStore = ZoneRuntime.rules(origin);
        var newStore = origin == destination ? oldStore : ZoneRuntime.rules(destination);
        boolean events = callbacks && !INSIDE_CALLBACK.contains(player)
                && (ZoneSignal.BEFORE_ENTER.listening() || ZoneSignal.BEFORE_LEAVE.listening());
        if (!events && !oldStore.uses("exit") && !newStore.uses("enter")
                && !(teleport && (oldStore.uses("teleport") || newStore.uses("teleport")))) return false;
        var left = oldStore.index.at(from.getX(), from.getY(), from.getZ());
        var entered = newStore.index.at(to.getX(), to.getY(), to.getZ());
        if (denied(left, entered, player, teleport)) return true;
        if (!events || (left.isEmpty() && entered.isEmpty())) return false;

        INSIDE_CALLBACK.add(player);
        try {
            String reason = teleport ? "teleport" : "move";
            return canceled(ZoneSignal.BEFORE_LEAVE, left, player, origin, destination, to, reason)
                    || canceled(ZoneSignal.BEFORE_ENTER, entered, player, destination, destination, to, reason)
                    || player.serverLevel() != origin || !player.blockPosition().equals(from);
        } finally {
            INSIDE_CALLBACK.remove(player);
        }
    }

    // 先判断传送的两个端点，再把集合缩减为实际跨越的边界。
    static boolean denied(Set<Zone> left, Set<Zone> entered, ServerPlayer player, boolean teleport) {
        if (teleport && (ZoneStore.denied(left, "teleport", player, null)
                || ZoneStore.denied(entered, "teleport", player, null))) return true;
        left.removeIf(zone -> entered.remove(zone) || !zone.isActive());
        entered.removeIf(zone -> !zone.isActive());
        return ZoneStore.denied(left, "exit", player, null) || ZoneStore.denied(entered, "enter", player, null);
    }

    private static boolean canceled(ZoneSignal signal, Set<Zone> zones, ServerPlayer player, ServerLevel level,
                                    ServerLevel destination, BlockPos to, String reason) {
        if (!signal.listening() || zones.isEmpty()) return false;
        for (var zone : zones.stream().sorted(Zone.ORDER).toList()) {
            if (zone.isActive() && !zone.exempt(player) && signal.canceled(new ZoneEvent(level, zone, player,
                    0, reason, zone.getPlayerCount(), destination, to))) return true;
        }
        return false;
    }
}
