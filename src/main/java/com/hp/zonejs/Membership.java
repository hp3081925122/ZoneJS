package com.hp.zonejs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 每个实体独立记录连续停留的起点，只有坐标或索引版本变化才重查空间索引。
final class Membership<T> {
    enum Kind { ENTER, LEAVE, STAY }
    record Change<T>(T actor, Zone zone, Kind kind, long ticks, int count) {}
    private static final class State {
        int x, y, z;
        long revision = -1;
        long stamp;
        long last = Long.MIN_VALUE;
        final Map<Zone, Long> since = new LinkedHashMap<>();
    }

    private final Map<T, State> states = new HashMap<>();
    private final Map<Zone, Set<T>> occupants = new HashMap<>();

    int count(Zone zone) {
        var actors = occupants.get(zone);
        return actors == null ? 0 : actors.size();
    }

    List<T> inside(Zone zone) {
        var actors = occupants.get(zone);
        return actors == null ? List.of() : List.copyOf(actors);
    }

    List<Change<T>> sample(T actor, int x, int y, int z, long now, ZoneStore store, boolean stay) {
        State state = states.computeIfAbsent(actor, ignored -> new State());
        long stamp = store.index.stamp(x, z);
        boolean moved = state.revision != store.revision || state.stamp != stamp || state.x != x || state.y != y || state.z != z;
        if (!moved && (!stay || state.since.isEmpty() || state.last == now)) return List.of();
        var changes = new ArrayList<Change<T>>();
        if (moved) {
            state.x = x;
            state.y = y;
            state.z = z;
            state.revision = store.revision;
            state.stamp = stamp;
            for (var zone : List.copyOf(state.since.keySet())) {
                if (!zone.isActive() || !zone.contains(x,y,z)) changes.add(leave(actor, state, zone, now));
            }
            for (var zone : store.index.orderedAt(x,y,z)) {
                if (!zone.isActive() || state.since.containsKey(zone)) continue;
                state.since.put(zone, now);
                occupants.computeIfAbsent(zone, ignored -> new java.util.LinkedHashSet<>()).add(actor);
                changes.add(new Change<>(actor, zone, Kind.ENTER, 0, count(zone)));
            }
        }
        if (stay && now != state.last) {
            state.since.forEach((zone, start) -> {
                long ticks = now - start;
                if (ticks > 0 && ticks % 20 == 0) changes.add(new Change<>(actor, zone, Kind.STAY, ticks, count(zone)));
            });
        }
        state.last = now;
        return changes;
    }

    private Change<T> leave(T actor, State state, Zone zone, long now) {
        long ticks = Math.max(0, now - state.since.remove(zone));
        var actors = occupants.get(zone);
        actors.remove(actor);
        if (actors.isEmpty()) occupants.remove(zone);
        return new Change<>(actor, zone, Kind.LEAVE, ticks, actors.size());
    }

    List<Change<T>> detach(T actor, long now) {
        State state = states.remove(actor);
        if (state == null || state.since.isEmpty()) return List.of();
        var changes = new ArrayList<Change<T>>();
        for (var zone : List.copyOf(state.since.keySet())) changes.add(leave(actor, state, zone, now));
        return changes;
    }

    List<Change<T>> close(Zone zone, long now) {
        var changes = new ArrayList<Change<T>>();
        for (var actor : inside(zone)) changes.add(leave(actor, states.get(actor), zone, now));
        return changes;
    }

    void clear() {
        states.clear();
        occupants.clear();
    }
}
