package com.hp.zonejs;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static com.hp.zonejs.ZoneSignal.*;

@EventBusSubscriber(modid = "zonejs")
public final class ZoneRuntime {
    private static final Map<ServerLevel, ZoneRuntime> LEVELS = new IdentityHashMap<>();
    static ZoneStore rules(ServerLevel level) {
        var runtime = LEVELS.get(level);
        return runtime == null ? ZoneStore.of(level) : runtime.store;
    }
    final Membership<ServerPlayer> players = new Membership<>();
    private final Membership<Entity> entities = new Membership<>();
    private final ZoneStore store;
    private final ServerLevel level;
    List<Zone> restored = List.of();
    private boolean trackEntities;
    private ZoneCollisions collisions;

    void collisionChanged(Zone zone) {
        if (collisions != null) collisions.mark(zone);
    }

    private void sampleCollisions() {
        if (!COLLISION_START.listening() && !COLLISION_END.listening()) {
            collisions = null;
            return;
        }
        if (collisions == null) {
            collisions = new ZoneCollisions();
            store.zones.values().forEach(collisions::mark);
        }
        collisions.sample(store);
    }

    ZoneRuntime(ZoneStore store, ServerLevel level) {
        this.store = store;
        this.level = level;
    }

    private static ZoneRuntime open(ServerLevel level) {
        var runtime = LEVELS.get(level);
        if (runtime == null) {
            runtime = ZoneStore.of(level).runtime;
            LEVELS.put(level, runtime);
            var loaded = runtime.restored;
            runtime.restored = List.of();
            for (var zone : loaded) if (!zone.isRemoved()) runtime.signal(LOADED, zone, "load");
        }
        return runtime;
    }

    void signal(ZoneSignal signal, Zone zone, String reason) {
        signal.post(level, zone, null, 0, reason, players.count(zone));
    }

    void closeZone(Zone zone, String reason) {
        long now = level.getGameTime();
        var people = players.close(zone, now);
        var others = entities.close(zone, now);
        dispatch(people, reason);
        dispatch(others, reason);
        signal(zone.isRemoved() ? REMOVED : DEACTIVATED, zone, reason);
    }

    private void dispatch(List<? extends Membership.Change<? extends Entity>> changes, String reason) {
        for (var change : changes) {
            var actor = change.actor();
            var zone = change.zone();
            long ticks = change.ticks();
            boolean player = actor instanceof ServerPlayer;
            int count = player ? change.count() : players.count(zone);
            switch (change.kind()) {
                case LEAVE -> {
                    (player ? PLAYER_LEAVE : ENTITY_LEAVE).post(level, zone, actor, ticks, reason, count);
                    if (player && count == 0) EMPTY.post(level, zone, actor, ticks, reason, 0);
                }
                case STAY -> {
                    if (zone.isActive()) (player ? PLAYER_STAY : ENTITY_STAY).post(level, zone, actor, ticks, "stay", count);
                }
                case ENTER -> {
                    if (!zone.isActive() || actor.isRemoved() || actor.level() != level) continue;
                    if (!player) {
                        ENTITY_ENTER.post(level, zone, actor, 0, reason, count);
                        continue;
                    }
                    boolean first = !zone.isDiscovered();
                    boolean visit = zone.discover(actor.getStringUUID(), level.getGameTime());
                    PLAYER_ENTER.post(level, zone, actor, 0, reason, count);
                    if (zone.isActive() && first) DISCOVERED.post(level, zone, actor, 0, reason, count);
                    if (zone.isActive() && visit) FIRST_ENTER.post(level, zone, actor, 0, reason, count);
                    if (zone.isActive() && count == 1 && players.count(zone) > 0) {
                        OCCUPIED.post(level, zone, actor, 0, reason, count);
                    }
                }
            }
        }
    }

    private void samplePlayer(ServerPlayer player, String reason) {
        if (!player.isAlive() || player.level() != level || !player.isAddedToLevel()) return;
        dispatch(players.sample(player, player.getBlockX(), player.getBlockY(), player.getBlockZ(),
                level.getGameTime(), store, PLAYER_STAY.listening()), reason);
    }

    private void sampleEntity(Entity entity) {
        if (entity instanceof ServerPlayer || !entity.isAlive() || entity.level() != level || !entity.isAddedToLevel()) return;
        dispatch(entities.sample(entity, entity.getBlockX(), entity.getBlockY(), entity.getBlockZ(),
                level.getGameTime(), store, ENTITY_STAY.listening()), "position");
    }

    private void detach(Entity actor, String reason) {
        long now = level.getGameTime();
        if (actor instanceof ServerPlayer player) dispatch(players.detach(player, now), reason);
        else dispatch(entities.detach(actor, now), reason);
    }

    private void atPosition(ZoneSignal signal, Entity actor, String reason) {
        if (!signal.listening()) return;
        var hits = store.index.at(actor.getBlockX(), actor.getBlockY(), actor.getBlockZ());
        for (var zone : hits.stream().sorted(Zone.ORDER).toList()) {
            if (zone.isActive()) signal.post(level, zone, actor, 0, reason, players.count(zone));
        }
    }

    @SubscribeEvent
    public static void startTick(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var runtime = open(level);
        runtime.store.updateFollowers();
        boolean watch = !runtime.store.zones.isEmpty() && (ENTITY_ENTER.listening() || ENTITY_LEAVE.listening() || ENTITY_STAY.listening());
        if (!watch && runtime.trackEntities) runtime.entities.clear();
        runtime.trackEntities = watch;
    }

    @SubscribeEvent
    public static void endTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var runtime = LEVELS.get(level);
        if (runtime == null) return;
        if (runtime.store.zones.isEmpty()) {
            // 最后两个区域一同删除时仍需结算分离事件。
            if (runtime.collisions != null) runtime.sampleCollisions();
            return;
        }
        runtime.store.schedule.tick(level.getGameTime());
        // 玩家传送时可能修改维度玩家列表，遍历快照也能覆盖骑乘玩家。
        for (var player : List.copyOf(level.players())) runtime.samplePlayer(player, "position");
        runtime.sampleCollisions();
    }

    @SubscribeEvent
    public static void entityTick(EntityTickEvent.Post event) {
        var entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        var runtime = LEVELS.get(level);
        if (runtime == null || !runtime.trackEntities) return;
        runtime.sampleEntity(entity);
        // 骑乘者走原版独立的乘客更新流程，不一定收到普通实体刻事件。
        if (entity.isVehicle()) entity.getPassengersAndSelf().filter(e -> e != entity).forEach(runtime::sampleEntity);
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var runtime = open(player.serverLevel());
        if (runtime.store.zones.isEmpty()) return;
        runtime.samplePlayer(player, "login");
        runtime.atPosition(LOGIN, player, "login");
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var runtime = open(player.serverLevel());
        if (runtime.store.zones.isEmpty()) return;
        runtime.samplePlayer(player, "respawn");
        runtime.atPosition(RESPAWN, player, "respawn");
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var runtime = LEVELS.get(player.serverLevel());
        if (runtime == null) return;
        runtime.atPosition(LOGOUT, player, "logout");
        runtime.detach(player, "logout");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        var actor = event.getEntity();
        if (!(actor.level() instanceof ServerLevel level)) return;
        var runtime = LEVELS.get(level);
        if (runtime == null) return;
        runtime.atPosition(actor instanceof ServerPlayer ? PLAYER_DEATH : ENTITY_DEATH, actor, "death");
        runtime.detach(actor, "death");
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var runtime = LEVELS.get(level);
        if (runtime == null) return;
        var entity = event.getEntity();
        String reason = switch (entity.getRemovalReason()) {
            case CHANGED_DIMENSION -> "dimension";
            case KILLED -> "death";
            case UNLOADED_TO_CHUNK, UNLOADED_WITH_PLAYER -> "unload";
            case DISCARDED -> "discard";
            case null -> "untracked";
        };
        runtime.detach(entity, reason);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var runtime = LEVELS.remove(level);
        if (runtime == null) return;
        runtime.entities.clear();
        runtime.players.clear();
        for (var zone : List.copyOf(runtime.store.zones.values())) {
            if (!zone.isRemoved()) runtime.signal(UNLOADED, zone, "unload");
        }
    }
}
