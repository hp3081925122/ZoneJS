package com.hp.zonejs;

import dev.latvian.mods.kubejs.event.KubeEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

public final class ZoneEvent implements KubeEvent {
    public final ServerLevel level;
    public final Zone zone;
    public final Entity entity;
    public final ServerPlayer player;
    public final long stayTicks;
    public final String reason;
    public final int playerCount;
    public final BlockPos destination;
    public final ServerLevel destinationLevel;
    public final String timerId;
    public final long interval;
    public final Zone otherZone;
    public final BlockPos pos;
    public final BlockState blockState;
    public final InteractionHand hand;
    public final ItemStack item;
    public final Entity target;

    record Action(BlockPos pos, BlockState state, InteractionHand hand, ItemStack item, Entity target) {}

    ZoneEvent(ServerLevel level, Zone zone, Zone other, String reason) {
        this(level, zone, null, 0, reason, zone.getPlayerCount(), null, null, "", 0, other, null);
    }

    ZoneEvent(ServerPlayer player, Zone zone, String reason, Action action) {
        this(player.serverLevel(), zone, player, 0, reason, zone.getPlayerCount(), null, null, "", 0, null, action);
    }

    ZoneEvent(ServerLevel level, Zone zone, String timerId, long interval) {
        this(level, zone, null, 0, "timer", zone.getPlayerCount(), null, null, timerId, interval, null, null);
    }

    ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count) {
        this(level, zone, entity, ticks, reason, count, null, null);
    }

    ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count,
              ServerLevel destinationLevel, BlockPos destination) {
        this(level, zone, entity, ticks, reason, count, destinationLevel, destination, "", 0, null, null);
    }

    private ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count,
              ServerLevel destinationLevel, BlockPos destination, String timerId, long interval, Zone other, Action action) {
        otherZone = other;
        pos = action == null ? null : action.pos();
        blockState = action == null ? null : action.state();
        hand = action == null ? null : action.hand();
        item = action == null ? null : action.item();
        target = action == null ? null : action.target();
        this.timerId = timerId;
        this.interval = interval;
        this.destination = destination;
        this.destinationLevel = destinationLevel;
        this.level = level;
        this.zone = zone;
        this.entity = entity;
        player = entity instanceof ServerPlayer p ? p : null;
        stayTicks = ticks;
        this.reason = reason;
        playerCount = count;
    }
}
