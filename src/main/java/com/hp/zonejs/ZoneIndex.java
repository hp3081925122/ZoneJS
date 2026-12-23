package com.hp.zonejs;

import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

final class ZoneIndex {
    private static final class Bucket {
        final Set<Zone> zones = new HashSet<>();
        Zone[] sorted;

        Zone[] ordered() {
            if (sorted == null) {
                sorted = zones.toArray(Zone[]::new);
                Arrays.sort(sorted, Zone.ORDER);
            }
            return sorted;
        }
    }
    private final Map<Integer, Map<Long, Bucket>> grids = new HashMap<>();
    private final long[] changes = new long[4096];

    // 移动只让新旧范围覆盖的格子失效。散列冲突至多多做一次查询，不会漏掉静止实体。
    private static int slot(int x, int z) {
        return (x * 31 + z) & 4095;
    }

    long stamp(int x, int z) { return changes[slot(x >> 6, z >> 6)]; }

    boolean invalidate(Bounds box) {
        int x1 = box.minX() >> 6, x2 = box.maxX() >> 6;
        int z1 = box.minZ() >> 6, z2 = box.maxZ() >> 6;
        if ((x2 - x1 + 1L) * (z2 - z1 + 1L) > 64) return false;
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) changes[slot(x, z)]++;
        }
        return true;
    }

    // 最细一层是区块。向上选择能让区域最多跨越四个格子的层级。
    private static int scale(Bounds box) {
        int shift = 4;
        long span = Math.max((long) box.maxX() - box.minX(), (long) box.maxZ() - box.minZ());
        while ((1L << shift) <= span && shift < 31) shift++;
        return shift;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    static boolean sameCells(Bounds a, Bounds b) {
        int s = scale(a);
        return s == scale(b) && (a.minX() >> s) == (b.minX() >> s) && (a.maxX() >> s) == (b.maxX() >> s)
                && (a.minZ() >> s) == (b.minZ() >> s) && (a.maxZ() >> s) == (b.maxZ() >> s);
    }

    void reorder(Zone zone) {
        int shift = scale(zone.getBounds());
        var grid = grids.get(shift);
        cells(zone.getBounds(), shift, k -> grid.get(k).sorted = null);
    }

    private static void cells(Bounds box, int shift, LongConsumer action) {
        for (int x = box.minX() >> shift; x <= (box.maxX() >> shift); x++) {
            for (int z = box.minZ() >> shift; z <= (box.maxZ() >> shift); z++) action.accept(key(x, z));
        }
    }

    void add(Zone zone) {
        int shift = scale(zone.getBounds());
        var grid = grids.computeIfAbsent(shift, ignored -> new HashMap<>());
        cells(zone.getBounds(), shift, k -> {
            var bucket = grid.computeIfAbsent(k, ignored -> new Bucket());
            bucket.zones.add(zone);
            bucket.sorted = null;
        });
    }

    void remove(Zone zone) {
        int shift = scale(zone.getBounds());
        var grid = grids.get(shift);
        cells(zone.getBounds(), shift, k -> {
            var bucket = grid.get(k);
            bucket.zones.remove(zone);
            bucket.sorted = null;
            if (bucket.zones.isEmpty()) grid.remove(k);
        });
        if (grid.isEmpty()) grids.remove(shift);
    }

    Set<Zone> at(int x, int y, int z) {
        var hits = new HashSet<Zone>();
        grids.forEach((shift, grid) -> {
            var bucket = grid.get(key(x >> shift, z >> shift));
            if (bucket != null) {
                for (var zone : bucket.zones) if (zone.contains(x, y, z)) hits.add(zone);
            }
        });
        return hits;
    }

    // 每个区域只属于一层，单点在每层只命中一个格子，无需构造哈希集合去重。
    List<Zone> orderedAt(int x, int y, int z) {
        ArrayList<Zone> hits = null;
        boolean merge = false;
        for (var entry : grids.entrySet()) {
            int shift = entry.getKey();
            var bucket = entry.getValue().get(key(x >> shift, z >> shift));
            if (bucket == null) continue;
            int before = hits == null ? 0 : hits.size();
            for (var zone : bucket.ordered()) {
                if (!zone.contains(x,y,z)) continue;
                if (hits == null) hits = new ArrayList<>(Math.min(128, bucket.zones.size()));
                hits.add(zone);
            }
            if (before > 0 && hits.size() > before) merge = true;
        }
        if (hits == null) return List.of();
        if (merge) hits.sort(Zone.ORDER);
        return hits;
    }

    Zone decidingAt(int x, int y, int z, String rule, ServerPlayer actor, String item) {
        Zone winner = null;
        for (var entry : grids.entrySet()) {
            int shift = entry.getKey();
            var bucket = entry.getValue().get(key(x >> shift, z >> shift));
            if (bucket == null) continue;
            for (var zone : bucket.ordered()) {
                if (winner != null && Zone.ORDER.compare(zone,winner) >= 0) break;
                if (zone.contains(x,y,z) && zone.applies(rule,actor,item)) {
                    winner = zone;
                    break;
                }
            }
        }
        return winner;
    }

    Set<Zone> intersecting(Bounds query) {
        var hits = candidates(query);
        hits.removeIf(zone -> !zone.overlaps(query));
        return hits;
    }

    Set<Zone> candidates(Bounds query) {
        var hits = new HashSet<Zone>();
        grids.forEach((shift, grid) -> {
            long width = (query.maxX() >> shift) - (query.minX() >> shift) + 1L;
            long depth = (query.maxZ() >> shift) - (query.minZ() >> shift) + 1L;
            // 大范围查询只遍历已存在的格子，避免枚举空白世界。
            if (width * depth > grid.size()) {
                grid.values().forEach(bucket -> hits.addAll(bucket.zones));
            } else {
                cells(query, shift, k -> {
                    var bucket = grid.get(k);
                    if (bucket != null) hits.addAll(bucket.zones);
                });
            }
        });
        return hits;
    }
}
