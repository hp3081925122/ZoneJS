package com.hp.zonejs;

import net.minecraft.server.permissions.Permissions;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.resources.Identifier;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

public final class Zones {
    public Bounds getSelection(ServerPlayer player) {
        ZoneStore.of(player.level());
        var editor = ZoneEditor.current(player);
        return editor == null || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) ? null : editor.selection();
    }

    public boolean preview(ServerPlayer player, Zone zone) {
        var store = ZoneStore.of(player.level());
        if (zone == null || store.zones.get(zone.getUuid()) != zone) return false;
        return ZoneEditor.get(player).showFromScript(player, zone);
    }

    public void hidePreview(ServerPlayer player) {
        ZoneStore.of(player.level());
        var editor = ZoneEditor.current(player);
        if (editor != null) editor.hide(player);
    }

    public boolean allows(ServerLevel level, int x, int y, int z, String rule) {
        return !ZoneStore.of(level).denied(ZonePolicy.checked(rule), x, y, z, null, null);
    }

    public boolean allows(Entity entity, String rule) {
        return !ZoneStore.of(levelOf(entity)).denied(ZonePolicy.checked(rule), entity.getBlockX(), entity.getBlockY(),
                entity.getBlockZ(), entity instanceof net.minecraft.server.level.ServerPlayer player ? player : null, null);
    }
    private static ServerLevel levelOf(Entity entity) {
        if (entity.level() instanceof ServerLevel level) return level;
        throw new IllegalArgumentException("Expected a server-side entity");
    }

    private static List<Zone> select(Collection<Zone> zones, Predicate<Zone> filter) {
        return zones.stream().filter(filter).sorted(Zone.ORDER).toList();
    }

    public Zone create(ServerLevel level, String id, int x, int y, int z, int x2, int y2, int z2) {
        return ZoneStore.of(level).create(id, Bounds.between(x, y, z, x2, y2, z2), level.getGameTime());
    }

    public ZoneShape box(int x, int y, int z, int x2, int y2, int z2) {
        return ZoneShape.box(Bounds.between(x,y,z,x2,y2,z2));
    }

    public ZoneShape sphere(int x, int y, int z, int radius) {
        return ZoneShape.round(x,y,z,radius,y,true);
    }

    public ZoneShape cylinder(int x, int z, int radius, int minY, int maxY) {
        return ZoneShape.round(x,minY,z,radius,maxY,false);
    }

    public ZoneShape polygon(int minY, int maxY, int[] xz) { return ZoneShape.polygon(minY,maxY,xz); }

    public Zone create(ServerLevel level, String id, ZoneShape shape) {
        return ZoneStore.of(level).create(id, shape, level.getGameTime());
    }

    public Zone temporary(ServerLevel level, String id, int x, int y, int z, int x2, int y2, int z2, long ticks) {
        return ZoneStore.of(level).temporary(id, Bounds.between(x, y, z, x2, y2, z2), level.getGameTime(), ticks);
    }

    public Zone getOrCreate(ServerLevel level, String id, int x, int y, int z, int x2, int y2, int z2) {
        var store = ZoneStore.of(level);
        var bounds = Bounds.between(x, y, z, x2, y2, z2);
        return store.index.at(x, y, z).stream()
                .filter(zone -> zone.persistent && zone.origin() == null && zone.getShapeType().equals("box")
                        && zone.getId().equals(id) && zone.getBounds().equals(bounds))
                .min(Zone.ORDER).orElseGet(() -> store.create(id, bounds, level.getGameTime()));
    }

    public Zone getByUUID(ServerLevel level, String uuid) { return ZoneStore.of(level).zones.get(uuid); }
    public int count(ServerLevel level) { return ZoneStore.of(level).zones.size(); }
    public List<Zone> all(ServerLevel level) { return select(ZoneStore.of(level).zones.values(), zone -> true); }
    public List<Zone> byId(ServerLevel level, String id) {
        return select(ZoneStore.of(level).zones.values(), zone -> zone.getId().equals(id));
    }
    public List<Zone> byStructure(ServerLevel level, String id) {
        return select(ZoneStore.of(level).zones.values(), zone -> zone.getSourceType().equals("structure")
                && zone.getSourceId().equals(id));
    }
    public List<Zone> byTemplate(ServerLevel level, String id) {
        String key = Identifier.parse(id).toString();
        return select(ZoneStore.of(level).zones.values(), zone -> key.equals(zone.getSourceId())
                && ("template".equals(zone.getSourceType()) || "embedded".equals(zone.getSourceType())));
    }
    public List<Zone> byTemplateFile(ServerLevel level, String file) {
        return byTemplate(level, ZoneDefinitions.Builder.templateKey(file));
    }

    public List<Zone> copy(ServerLevel level, List<Zone> sources, int dx, int dy, int dz) {
        return ZoneStore.of(level).copy(sources, dx, dy, dz, level.getGameTime());
    }
    public List<Zone> byTag(ServerLevel level, String tag) {
        return select(ZoneStore.of(level).zones.values(), zone -> zone.hasTag(tag));
    }
    public List<Zone> byName(ServerLevel level, String name) {
        return select(ZoneStore.of(level).zones.values(), zone -> zone.getName().equals(name));
    }

    public List<Zone> at(ServerLevel level, int x, int y, int z) {
        return List.copyOf(ZoneStore.of(level).index.orderedAt(x,y,z));
    }
    public List<Zone> at(Entity entity) {
        return at(levelOf(entity), entity.getBlockX(), entity.getBlockY(), entity.getBlockZ());
    }
    public Zone primary(Entity entity) {
        return at(entity).stream().filter(Zone::isActive).findFirst().orElse(null);
    }
    public List<Zone> intersecting(ServerLevel level, int x, int y, int z, int x2, int y2, int z2) {
        return ZoneStore.of(level).index.intersecting(Bounds.between(x, y, z, x2, y2, z2))
                .stream().sorted(Zone.ORDER).toList();
    }

    public List<Zone> within(Entity entity, int radius) {
        return within(levelOf(entity), entity.getBlockX(), entity.getBlockY(), entity.getBlockZ(), radius);
    }
    public List<Zone> within(ServerLevel level, int x, int y, int z, int radius) {
        if (radius < 0) throw new IllegalArgumentException("Negative zone radius");
        var range = new Bounds(lower(x, radius), lower(y, radius), lower(z, radius),
                upper(x, radius), upper(y, radius), upper(z, radius));
        return select(ZoneStore.of(level).index.intersecting(range),
                zone -> zone.distanceSquared(x, y, z) <= (double) radius * radius);
    }

    private static int lower(int value, int radius) { return (int) Math.max(Integer.MIN_VALUE, (long) value - radius); }
    private static int upper(int value, int radius) { return (int) Math.min(Integer.MAX_VALUE, (long) value + radius); }

    public Zone nearest(Entity entity) { return nearest(entity, ""); }
    public Zone nearest(Entity entity, String selector) {
        return nearest(levelOf(entity), entity.getBlockX(), entity.getBlockY(), entity.getBlockZ(), selector);
    }
    public Zone nearest(ServerLevel level, int x, int y, int z, String selector) {
        boolean tag = selector.startsWith("#");
        String key = tag ? selector.substring(1) : selector;
        var zones = ZoneStore.of(level).zones.values();
        Zone winner = null;
        double best = Double.POSITIVE_INFINITY;
        // 包围盒距离是实际距离的下界，先找最近的候选，再跳过不可能更近的形状。
        for (var zone : zones) {
            if (!selector.isEmpty() && !(tag ? zone.hasTag(key) : zone.getId().equals(key))) continue;
            double bound = zone.getBounds().distanceSquared(x,y,z);
            if (bound < best) {
                best = bound;
                winner = zone;
                if (best == 0) break;
            }
        }
        if (winner == null) return null;
        best = winner.distanceSquared(x,y,z);
        for (var zone : zones) {
            if (zone == winner || zone.getBounds().distanceSquared(x,y,z) > best) continue;
            if (!selector.isEmpty() && !(tag ? zone.hasTag(key) : zone.getId().equals(key))) continue;
            double distance = zone.distanceSquared(x,y,z);
            if (distance < best || distance == best && Zone.ORDER.compare(zone,winner) < 0) {
                best = distance;
                winner = zone;
            }
        }
        return winner;
    }
}
