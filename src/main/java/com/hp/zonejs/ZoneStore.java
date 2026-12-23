package com.hp.zonejs;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.Set;
import java.util.HashSet;
import net.minecraft.server.level.ServerPlayer;

final class ZoneStore extends SavedData {
    final String dimension;
    final Map<String, Zone> zones = new LinkedHashMap<>();
    final ZoneIndex index = new ZoneIndex();
    final ZoneSchedule schedule = new ZoneSchedule(this);
    final Set<Zone> followers = new HashSet<>();
    final ZoneRuntime runtime;
    long revision;
    private Set<String> usedRules;

    void invalidateRules() { usedRules = null; }

    boolean uses(String rule) {
        if (usedRules == null) {
            usedRules = new HashSet<>();
            for (var zone : zones.values()) {
                if (!zone.isActive()) continue;
                for (String key : zone.policy.keySet()) {
                    usedRules.add(key.startsWith("item:") ? "itemUse" : key);
                }
            }
        }
        return usedRules.contains(rule);
    }

    boolean denied(String rule, int x, int y, int z, ServerPlayer actor, String item) {
        if (!uses(rule)) return false;
        return denied(index.decidingAt(x,y,z,rule,actor,item), rule, item);
    }

    static boolean denied(Set<Zone> candidates, String rule, ServerPlayer actor, String item) {
        return denied(decidingZone(candidates, rule, actor, item), rule, item);
    }

    private static boolean denied(Zone winner, String rule, String item) {
        if (winner == null) return false;
        return !winner.policy.getBooleanOr(item != null && winner.policy.contains(item) ? item : rule, false);
    }

    static Zone decidingZone(Set<Zone> candidates, String rule, ServerPlayer actor, String item) {
        Zone winner = null;
        for (var zone : candidates) {
            if ((winner != null && Zone.ORDER.compare(zone, winner) >= 0) || !zone.applies(rule,actor,item)) continue;
            winner = zone;
        }
        return winner;
    }
    private final Map<Zone.Origin, Zone> origins = new HashMap<>();
    private final Thread owner = Thread.currentThread();
    final ServerLevel level;
    private RuntimeException loadFailure;

    ZoneStore(ServerLevel level, String dimension) {
        this.level = level;
        this.dimension = dimension;
        runtime = level == null ? null : new ZoneRuntime(this, level);
    }

    private static final SavedDataType<ZoneStore> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("zonejs", "zones"), ZoneStore::create,
            level -> CompoundTag.CODEC.xmap(root -> create(level).read(root), ZoneStore::save));

    private static ZoneStore create(ServerLevel level) {
        return new ZoneStore(level, level.dimension().identifier().toString());
    }

    static ZoneStore of(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Zones require the server thread");
        var store = level.getDataStorage().computeIfAbsent(TYPE);
        store.check();
        return store;
    }

    boolean matches(Level other) { return level == other; }

    void check() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Zones require the server thread");
        if (loadFailure != null) throw new IllegalStateException("Cannot load ZoneJS data for " + dimension, loadFailure);
    }

    ZoneStore read(CompoundTag root) {
        try {
            if (root.getIntOr("version", 0) != 1 || !(root.get("zones") instanceof CompoundTag entries)) {
                throw new IllegalArgumentException("Invalid or unsupported ZoneJS save format");
            }
            for (String key : entries.keySet()) {
                var zone = new Zone(this, key, entries.getCompoundOrEmpty(key));
                if (zone.origin() != null && origins.putIfAbsent(zone.origin(), zone) != null) {
                    throw new IllegalArgumentException("Duplicate generated zone: " + key);
                }
                zones.put(key, zone);
                index.add(zone);
            }
            for (var zone : zones.values()) {
                var tag = entries.getCompoundOrEmpty(zone.getUuid());
                if (tag.contains("parent")) {
                    var parent = zones.get(tag.getStringOr("parent", ""));
                    if (parent == null) throw new IllegalArgumentException("Missing zone parent: " + zone.getUuid());
                    zone.link(parent);
                }
            }
            int reached = 0;
            for (var zone : zones.values()) if (zone.getParent() == null) reached += zone.restoreTree();
            if (reached != zones.size()) throw new IllegalArgumentException("Cyclic zone hierarchy in saved data");
            if (runtime != null) runtime.restored = List.copyOf(zones.values());
        } catch (RuntimeException error) {
            // 原版读取器会把反序列化异常当成无存档，保留失败状态以防空数据覆盖原文件。
            loadFailure = error;
        }
        return this;
    }

    Zone create(String id, Bounds box, long time) {
        var zone = allocate(id, box, time);
        if (runtime != null) runtime.signal(ZoneSignal.CREATED, zone, "manual");
        return zone;
    }

    Zone create(String id, ZoneShape shape, long time) {
        var zone = allocate(id, shape.getBounds(), time);
        zone.initShape(shape);
        if (runtime != null) runtime.signal(ZoneSignal.CREATED, zone, "manual");
        return zone;
    }

    Zone temporary(String id, Bounds box, long time, long ticks) {
        if (ticks <= 0 || ticks > Long.MAX_VALUE - time) throw new IllegalArgumentException("Invalid zone lifetime");
        var zone = allocate(id, box, time);
        zone.persistent = false;
        zone.expireAfter(ticks);
        if (runtime != null) runtime.signal(ZoneSignal.CREATED, zone, "temporary");
        return zone;
    }

    void updateFollowers() {
        if (followers.isEmpty()) return;
        for (var zone : List.copyOf(followers)) {
            if (!zone.isRemoved() && zone.isFollowing()) zone.updateTarget();
        }
    }

    private Zone allocate(String id, Bounds box, long time) {
        check();
        var zone = new Zone(this, id, box, time);
        zones.put(zone.getUuid(), zone);
        index.add(zone);
        if (runtime != null) runtime.collisionChanged(zone);
        revision++;
        setDirty();
        return zone;
    }

    Zone byOrigin(Zone.Origin origin) { return origins.get(origin); }

    List<Zone> copy(List<Zone> sources, int dx, int dy, int dz, long time) {
        check();
        // 先校验整批并转换所有坐标。重复引用合并，保留第一次出现的顺序。
        var prepared = new LinkedHashMap<Zone, ZoneTemplate.Entry>();
        var offset = new ZoneTemplate.Transform(dx, dy, dz, 1, 0, 0, 1);
        for (var source : sources) {
            if (source == null || zones.get(source.getUuid()) != source) {
                throw new IllegalArgumentException("Copy requires live zones in the specified level");
            }
            prepared.computeIfAbsent(source, zone -> zone.snapshot(-1).transform(offset));
        }
        var copies = new LinkedHashMap<Zone, Zone>();
        prepared.forEach((source, entry) -> {
            var copy = allocate(entry.id(), entry.bounds(), time);
            copy.restoreCopy(entry, source);
            copies.put(source, copy);
        });
        copies.forEach((source, copy) -> copy.link(copies.get(source.getParent())));
        var result = List.copyOf(copies.values());
        for (var copy : result) if (copy.getParent() == null) copy.restoreTree();
        if (runtime != null) for (var copy : result) {
            if (!copy.isRemoved()) runtime.signal(ZoneSignal.CREATED, copy, "copy");
        }
        return result;
    }

    Zone generate(Zone.Origin origin, Bounds bounds, List<Bounds> parts, long time) {
        check();
        if (origins.containsKey(origin)) return null;
        var zone = allocate(origin.definition(), bounds, time);
        zone.generated(origin, parts);
        origins.put(origin, zone);
        return zone;
    }

    void remove(Zone zone, String reason) {
        invalidateRules();
        revision++;
        if (zone.origin() != null) origins.remove(zone.origin());
        index.remove(zone);
        if (runtime != null) runtime.collisionChanged(zone);
        zones.remove(zone.getUuid());
        followers.remove(zone);
        schedule.clear(zone);
        setDirty();
        zone.unlink();
        if (runtime != null) runtime.closeZone(zone, reason);
    }

    @Override
    public boolean isDirty() {
        return loadFailure == null && (super.isDirty() || zones.values().stream().anyMatch(zone -> zone.persistent && zone.changed()));
    }

    CompoundTag save() {
        var root = new CompoundTag();
        check();
        root.putInt("version", 1);
        var entries = new CompoundTag();
        zones.forEach((key, zone) -> {
            if (zone.persistent) entries.put(key, zone.save());
        });
        root.put("zones", entries);
        return root;
    }
}
