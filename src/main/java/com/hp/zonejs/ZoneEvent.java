package com.hp.zonejs;

import dev.latvian.mods.kubejs.event.KubeEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;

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

    ZoneEvent(ServerLevel level, Zone zone, String timerId, long interval) {
        this(level, zone, null, 0, "timer", zone.getPlayerCount(), null, null, timerId, interval);
    }

    ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count) {
        this(level, zone, entity, ticks, reason, count, null, null);
    }

    ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count,
              ServerLevel destinationLevel, BlockPos destination) {
        this(level, zone, entity, ticks, reason, count, destinationLevel, destination, "", 0);
    }

    private ZoneEvent(ServerLevel level, Zone zone, Entity entity, long ticks, String reason, int count,
                      ServerLevel destinationLevel, BlockPos destination, String timerId, long interval) {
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
