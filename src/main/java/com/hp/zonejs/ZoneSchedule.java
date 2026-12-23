package com.hp.zonejs;

import net.minecraft.nbt.CompoundTag;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

// 每个维度只检查最早的到期时间。空名称保留给区域寿命，同一刻先处理到期再调用普通定时器。
final class ZoneSchedule {
    private record Task(Zone zone, String id, long due, long interval) {}
    private final TreeSet<Task> queue = new TreeSet<>(Comparator.comparingLong(Task::due)
            .thenComparing(Task::id).thenComparing(task -> task.zone.getUuid()));
    private final Map<Zone, Map<String, Task>> tasks = new HashMap<>();
    private final ZoneStore store;
    private long lastTick;

    ZoneSchedule(ZoneStore store) { this.store = store; }

    private long now() { return store.level == null ? lastTick : store.level.getGameTime(); }

    private void put(Task task) {
        var old = tasks.computeIfAbsent(task.zone, ignored -> new HashMap<>()).put(task.id, task);
        if (old != null) queue.remove(old);
        queue.add(task);
    }

    void schedule(Zone zone, String id, long delay, boolean repeat) {
        if (delay <= 0) throw new IllegalArgumentException("Zone timer delay must be positive");
        put(new Task(zone, id, Math.addExact(now(), delay), repeat ? delay : 0));
        if (zone.persistent) store.setDirty();
    }

    boolean cancel(Zone zone, String id) {
        var timers = tasks.get(zone);
        if (timers == null) return false;
        var task = timers.remove(id);
        if (task == null) return false;
        queue.remove(task);
        if (timers.isEmpty()) tasks.remove(zone);
        if (zone.persistent) store.setDirty();
        return true;
    }

    void clear(Zone zone) {
        var timers = tasks.remove(zone);
        if (timers != null) timers.values().forEach(queue::remove);
    }

    long remaining(Zone zone, String id) {
        var task = tasks.getOrDefault(zone, Map.of()).get(id);
        return task == null ? -1 : Math.max(0, task.due - now());
    }

    List<String> names(Zone zone) {
        return tasks.getOrDefault(zone, Map.of()).keySet().stream().filter(id -> !id.isEmpty()).sorted().toList();
    }

    void tick(long now) {
        lastTick = now;
        while (!queue.isEmpty() && queue.first().due <= now) {
            var task = queue.pollFirst();
            var zone = task.zone;
            if (task.id.isEmpty()) {
                // 回调可以续期、清除寿命或主动删除。删除前重新确认到期项仍属于本次任务。
                ZoneSignal.EXPIRED.post(store.level, zone, null, 0, "expired", zone.getPlayerCount());
                if (tasks.getOrDefault(zone, Map.of()).get("") == task) zone.remove("expired");
                continue;
            }
            if (task.interval > 0 && now <= Long.MAX_VALUE - task.interval) {
                put(new Task(zone, task.id, now + task.interval, task.interval));
                if (zone.persistent) store.setDirty();
            } else {
                cancel(zone, task.id);
            }
            if (ZoneSignal.TIMER.listening()) {
                ZoneSignal.TIMER.canceled(new ZoneEvent(store.level, zone, task.id, task.interval));
            }
        }
    }

    void save(Zone zone, CompoundTag root) {
        var timers = tasks.get(zone);
        if (timers == null) return;
        var entries = new CompoundTag();
        for (var task : timers.values()) {
            if (task.id.isEmpty()) {
                root.putLong("expires", task.due);
            } else {
                var tag = new CompoundTag();
                tag.putLong("due", task.due);
                tag.putLong("interval", task.interval);
                entries.put(task.id, tag);
            }
        }
        if (!entries.isEmpty()) root.put("timers", entries);
    }

    void read(Zone zone, CompoundTag root) {
        if (root.contains("expires")) put(new Task(zone, "", root.getLongOr("expires", 0L), 0));
        var entries = root.getCompoundOrEmpty("timers");
        for (String id : entries.keySet()) {
            var entry = entries.getCompoundOrEmpty(id);
            long interval = entry.getLongOr("interval", 0L);
            if (id.isBlank() || !entry.contains("due") || interval < 0) {
                throw new IllegalArgumentException("Invalid saved zone timer: " + id);
            }
            put(new Task(zone, id, entry.getLongOr("due", 0L), interval));
        }
    }
}
