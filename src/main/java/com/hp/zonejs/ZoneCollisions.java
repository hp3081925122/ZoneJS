package com.hp.zonejs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

// 每个维度只在有碰撞监听器时维护相交关系。每刻只检查几何或生效状态变化的区域。
final class ZoneCollisions {
    private final Map<Zone, Set<Zone>> neighbors = new HashMap<>();
    private final Set<Zone> dirty = new LinkedHashSet<>();
    private record Change(Zone first, Zone second, boolean start) {}

    void mark(Zone zone) { dirty.add(zone); }

    void sample(ZoneStore store) {
        if (dirty.isEmpty()) return;
        var changes = new ArrayList<Change>();
        for (var zone : dirty) {
            var previous = neighbors.get(zone);
            if (previous != null) {
                var iterator = previous.iterator();
                while (iterator.hasNext()) {
                    var other = iterator.next();
                    if (zone.isActive() && other.isActive() && zone.intersects(other)) continue;
                    iterator.remove();
                    var reverse = neighbors.get(other);
                    reverse.remove(zone);
                    if (reverse.isEmpty()) neighbors.remove(other);
                    changes.add(new Change(zone, other, false));
                }
                if (previous.isEmpty()) neighbors.remove(zone);
            }
            if (!zone.isActive()) continue;
            for (var other : store.index.candidates(zone.getBounds())) {
                if (other == zone || !other.isActive() || previous != null && previous.contains(other)) continue;
                if (dirty.contains(other) && zone.getUuid().compareTo(other.getUuid()) > 0) continue;
                if (!zone.intersects(other)) continue;
                neighbors.computeIfAbsent(zone, key -> new HashSet<>()).add(other);
                neighbors.computeIfAbsent(other, key -> new HashSet<>()).add(zone);
                changes.add(new Change(zone, other, true));
            }
        }
        // 先固定本刻快照，再回调脚本。监听器内的移动或移除留给下一刻结算。
        dirty.clear();
        for (var change : changes) {
            var signal = change.start ? ZoneSignal.COLLISION_START : ZoneSignal.COLLISION_END;
            if (!signal.listening()) continue;
            String reason = change.start ? "overlap" : "separated";
            signal.canceled(new ZoneEvent(store.level, change.first, change.second, reason));
            signal.canceled(new ZoneEvent(store.level, change.second, change.first, reason));
        }
    }
}
