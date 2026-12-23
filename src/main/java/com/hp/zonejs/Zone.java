package com.hp.zonejs;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;

public final class Zone extends ZonePolicy<Zone> {
    @Override Zone self() { return this; }
    @Override void beforePolicyChange() { check(); }
    @Override void policyChanged() {
        store.invalidateRules();
        changed("rules");
    }
    static final Comparator<Zone> ORDER = (a, b) -> {
        int result = Integer.compare(b.priority, a.priority);
        if (result == 0) result = Long.compare(a.createdTime, b.createdTime);
        return result == 0 ? a.uuid.compareTo(b.uuid) : result;
    };

    private final ZoneStore store;
    private final String uuid;
    private final String id;
    private final long createdTime;
    private final TreeSet<String> tags = new TreeSet<>();
    private final CompoundTag data;
    private final CompoundTag players;
    private CompoundTag savedData, savedPlayers;
    private Bounds bounds;
    private ZoneShape shape;
    private List<Bounds> pieces = List.of();
    private Origin origin;

    record Origin(String definition, String kind, String source, String anchor) {}
    private String name;
    private int priority;
    private boolean removed;
    private boolean active = true;
    private boolean effective = true;
    private Zone parent;
    private final LinkedHashSet<Zone> children = new LinkedHashSet<>();
    private UUID target;
    private int offsetX, offsetY, offsetZ;
    private boolean waiting;
    private boolean notifying;
    private CompoundTag discoveries = new CompoundTag();
    boolean persistent = true;
    private boolean templateExport = true;
    public boolean isPersistent() { return persistent; }
    public boolean isTemplateExportEnabled() { return templateExport; }
    public Zone setTemplateExport(boolean value) {
        check();
        if (templateExport != value) {
            templateExport = value;
            changed("templateExport");
        }
        return this;
    }

    Zone(ZoneStore store, String id, Bounds bounds, long time) {
        this.store = store;
        this.id = requireText(id);
        this.uuid = UUID.randomUUID().toString();
        this.bounds = bounds;
        this.createdTime = time;
        name = id;
        data = new CompoundTag();
        players = new CompoundTag();
    }

    Zone(ZoneStore store, String key, CompoundTag root) {
        this.store = store;
        uuid = UUID.fromString(key).toString();
        if (!uuid.equals(key)) throw new IllegalArgumentException("Invalid UUID: " + key);
        id = requireText(root.getStringOr("id", ""));
        name = requireText(root.getStringOr("name", ""));
        priority = root.getIntOr("priority", 0);
        active = !root.getBooleanOr("disabled", false);
        templateExport = !root.getBooleanOr("skipTemplate", false);
        if (root.contains("follow")) {
            target = UUID.fromString(root.getStringOr("follow", ""));
            offsetX = root.getIntOr("offsetX", 0);
            offsetY = root.getIntOr("offsetY", 0);
            offsetZ = root.getIntOr("offsetZ", 0);
            waiting = true;
            store.followers.add(this);
        }
        store.schedule.read(this, root);
        discoveries = root.getCompoundOrEmpty("discoveries").copy();
        policy.merge(root.getCompoundOrEmpty("rules"));
        createdTime = root.getLongOr("created", 0L);
        int[] b = root.getIntArray("bounds").orElseGet(() -> new int[0]);
        if (b.length != 6) throw new IllegalArgumentException("Expected six zone coordinates");
        bounds = Bounds.decode(b, 0);
        if (root.contains("shape")) {
            shape = ZoneShape.read(root.getCompoundOrEmpty("shape"), 1);
            if (!bounds.equals(shape.getBounds())) throw new IllegalArgumentException("Shape bounds mismatch");
        }
        if (root.contains("source")) {
            origin = new Origin(id, requireText(root.getStringOr("kind", "")), requireText(root.getStringOr("source", "")),
                    requireText(root.getStringOr("anchor", "")));
        }
        int[] flat = root.getIntArray("pieces").orElseGet(() -> new int[0]);
        if (flat.length % 6 != 0) throw new IllegalArgumentException("Invalid zone pieces");
        if (flat.length > 0) {
            var boxes = new ArrayList<Bounds>();
            for (int i = 0; i < flat.length; i += 6) boxes.add(Bounds.decode(flat, i));
            pieces = List.copyOf(boxes);
        }
        tags.addAll(root.getCompoundOrEmpty("tags").keySet());
        data = root.getCompoundOrEmpty("data").copy();
        players = root.getCompoundOrEmpty("players").copy();
    }

    private static String requireText(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Zone id, name or tag cannot be blank");
        return text;
    }

    private void check() {
        store.check();
        if (removed) throw new IllegalStateException("Removed zone: " + uuid);
    }

    public String getUuid() { return uuid; }
    public String getId() { return id; }
    public String getName() { return name; }
    public String getDimension() { return store.dimension; }
    public int getPriority() { return priority; }
    public long getCreatedTime() { return createdTime; }
    public Bounds getBounds() { return bounds; }
    public String getShapeType() { return shape != null ? shape.getType() : pieces.isEmpty() ? "box" : "pieces"; }
    public ZoneShape getShape() {
        if (shape != null) return shape;
        return pieces.isEmpty() ? ZoneShape.box(bounds) : ZoneShape.pieces(pieces, 0, pieces.size());
    }
    void initShape(ZoneShape value) { shape = value.getType().equals("box") ? null : value; }
    public Zone setShape(ZoneShape value) {
        check();
        if (value == null) throw new IllegalArgumentException("Missing zone shape");
        initShape(value);
        replace(value.getBounds(), List.of());
        return this;
    }
    public BlockPos getMin() { return new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()); }
    public BlockPos getMax() { return new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()); }
    public BlockPos getCenter() {
        return new BlockPos((int) (((long) bounds.minX() + bounds.maxX()) >> 1),
                (int) (((long) bounds.minY() + bounds.maxY()) >> 1),
                (int) (((long) bounds.minZ() + bounds.maxZ()) >> 1));
    }
    public List<String> getTags() { return List.copyOf(tags); }
    public boolean hasTag(String tag) { return tags.contains(tag); }
    boolean hasTags() { return !tags.isEmpty(); }
    public boolean isActive() { return effective && !removed; }
    boolean applies(String rule, ServerPlayer actor, String item) {
        return isActive() && (policy.contains(rule) || item != null && policy.contains(item)) && !exempt(actor);
    }
    public boolean isEnabled() { return active; }
    public boolean isDiscovered() { return !discoveries.isEmpty(); }
    public boolean hasVisited(String uuid) { return discoveries.contains(UUID.fromString(uuid).toString()); }
    public boolean hasVisited(ServerPlayer player) { return discoveries.contains(player.getStringUUID()); }
    public int getVisitorCount() { return discoveries.keySet().size(); }
    public int getPlayerCount() { return store.runtime == null ? 0 : store.runtime.players.count(this); }
    public List<ServerPlayer> getPlayers() {
        return store.runtime == null ? List.of() : store.runtime.players.inside(this);
    }

    // 即使没有进出监听器也能查询。空间索引只给候选实体，最终按脚下方块判定形状。
    public List<Entity> getEntities() {
        check();
        var area = new AABB(bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX() + 1D, bounds.maxY() + 1D, bounds.maxZ() + 1D);
        return List.copyOf(store.level.getEntities((Entity) null, area,
                entity -> !(entity instanceof Player) && !entity.isRemoved() && contains(entity)));
    }
    public int getEntityCount() { return getEntities().size(); }

    public Zone copyBy(int dx, int dy, int dz) {
        check();
        return store.copy(List.of(this), dx, dy, dz, store.level.getGameTime()).getFirst();
    }

    boolean discover(String uuid, long now) {
        if (discoveries.contains(uuid)) return false;
        discoveries.putLong(uuid, now);
        store.setDirty();
        return true;
    }

    public Zone setActive(boolean value) {
        check();
        if (active == value) return this;
        active = value;
        store.setDirty();
        refresh(value ? "activated" : "deactivated");
        return this;
    }

    public Zone getParent() { return parent; }
    public Zone getRoot() {
        Zone root = this;
        while (root.parent != null) root = root.parent;
        return root;
    }
    public List<Zone> getChildren() { return children.stream().sorted(ORDER).toList(); }
    public List<Zone> getDescendants() {
        var result = new ArrayList<>(getChildren());
        for (int i = 0; i < result.size(); i++) result.addAll(result.get(i).getChildren());
        return List.copyOf(result);
    }

    void link(Zone next) {
        if (parent != null) parent.children.remove(this);
        parent = next;
        if (parent != null) parent.children.add(this);
    }

    public Zone setParent(Zone next) {
        check();
        if (next == parent) return this;
        if (next != null && (next.store != store || next.removed)) {
            throw new IllegalArgumentException("Parent must be a live zone in this level");
        }
        for (Zone p = next; p != null; p = p.parent) {
            if (p == this) throw new IllegalArgumentException("Cyclic zone hierarchy");
        }
        link(next);
        refresh("parent");
        if (!removed) changed("parent");
        return this;
    }

    public Zone detachParent() { return setParent(null); }

    void unlink() {
        link(null);
        for (var child : List.copyOf(children)) {
            if (child.parent == this && !child.removed) child.detachParent();
        }
    }

    // 从根向下更新，先让整棵子树状态一致，再允许脚本修改关系。
    int restoreTree() {
        var nodes = new ArrayList<Zone>();
        nodes.add(this);
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            node.effective = node.enabledHere();
            nodes.addAll(node.children);
        }
        return nodes.size();
    }

    private boolean enabledHere() {
        return active && !waiting && (parent == null || parent.isActive());
    }

    private void refresh(String reason) {
        if (effective == enabledHere()) return;
        boolean activating = !effective;
        var changes = new ArrayList<Zone>();
        changes.add(this);
        for (int i = 0; i < changes.size(); i++) {
            var node = changes.get(i);
            node.effective = activating;
            for (var child : node.children) {
                if (child.effective != child.enabledHere()) changes.add(child);
            }
        }
        store.invalidateRules();
        store.revision++;
        if (store.runtime == null) return;
        changes.forEach(store.runtime::collisionChanged);
        for (var zone : changes) {
            if (zone.removed || zone.effective != activating) continue;
            String cause = zone == this ? reason : "parent";
            if (activating) store.runtime.signal(ZoneSignal.ACTIVATED, zone, cause);
            else store.runtime.closeZone(zone, cause);
        }
    }

    private void changed(String field) {
        if (persistent) store.setDirty();
        if (store.runtime == null || notifying) return;
        notifying = true;
        try {
            store.runtime.signal(ZoneSignal.CHANGED, this, field);
        } finally {
            notifying = false;
        }
    }
    public boolean isRemoved() { return removed; }
    void generated(Origin source, List<Bounds> parts) {
        origin = source;
        pieces = List.copyOf(parts);
    }

    Origin origin() { return origin; }

    ZoneTemplate.Entry snapshot(int parentIndex) {
        return new ZoneTemplate.Entry(id, name, priority, active, parentIndex, bounds, pieces, shape,
                List.copyOf(tags), ZoneTemplate.portableRules(policy), data.copy());
    }

    void restoreTemplate(ZoneTemplate.Entry entry, Zone newParent) {
        name = entry.name();
        priority = entry.priority();
        active = entry.active();
        shape = entry.shape();
        tags.addAll(entry.tags());
        policy.merge(entry.rules());
        data.merge(entry.data());
        link(newParent);
        effective = enabledHere();
        store.invalidateRules();
    }
    void restoreCopy(ZoneTemplate.Entry entry, Zone source) {
        restoreTemplate(entry, null);
        pieces = entry.pieces();
        persistent = source.persistent;
        templateExport = source.templateExport;
        long remaining = source.getRemainingTicks();
        if (remaining >= 0) expireAfter(Math.max(1, remaining));
    }
    void configure(ZoneDefinitions.Rule rule) {
        policy.merge(rule.policy());
        store.invalidateRules();
        name = rule.name();
        priority = rule.priority();
        persistent = rule.persistent();
        if (rule.lifetime() > 0) expireAfter(rule.lifetime());
        tags.addAll(rule.tags());
    }
    public String getSourceType() { return origin == null ? "manual" : origin.kind; }
    public String getSourceId() { return origin == null ? "" : origin.source; }
    public String getSourceAnchor() { return origin == null ? "" : origin.anchor; }
    public List<Bounds> getPieces() { return pieces; }
    public boolean contains(int x, int y, int z) {
        if (removed || !bounds.contains(x, y, z)) return false;
        if (shape != null) return shape.contains(x, y, z);
        for (var piece : pieces) if (piece.contains(x, y, z)) return true;
        return pieces.isEmpty();
    }
    public boolean contains(Entity entity) {
        return store.matches(entity.level()) && contains(entity.getBlockX(),
                entity.getBlockY(), entity.getBlockZ());
    }
    public boolean intersects(Zone other) {
        if (removed || other.removed || store != other.store || !bounds.intersects(other.bounds)) return false;
        if (shape != null && other.shape != null) return shape.intersects(other.shape);
        if (shape != null) return other.intersects(this);
        if (pieces.isEmpty()) return other.overlaps(bounds);
        for (var piece : pieces) if (other.overlaps(piece)) return true;
        return false;
    }
    boolean overlaps(Bounds box) {
        if (!bounds.intersects(box)) return false;
        if (shape != null) return shape.overlaps(box);
        for (var piece : pieces) if (piece.intersects(box)) return true;
        return pieces.isEmpty();
    }
    double distanceSquared(int x, int y, int z) {
        if (shape != null) return shape.distanceSquared(x, y, z);
        if (pieces.isEmpty()) return bounds.distanceSquared(x, y, z);
        double best = Double.POSITIVE_INFINITY;
        for (var piece : pieces) best = Math.min(best, piece.distanceSquared(x, y, z));
        return best;
    }
    public double distanceTo(int x, int y, int z) { return Math.sqrt(distanceSquared(x, y, z)); }

    public BlockPos randomPos() { return randomPos(32); }
    public BlockPos randomPos(int attempts) {
        check();
        return ZoneLocations.find(store.level, this, attempts, false);
    }
    public BlockPos randomSafePos() { return randomSafePos(32); }
    public BlockPos randomSafePos(int attempts) {
        check();
        return ZoneLocations.find(store.level, this, attempts, true);
    }

    public Zone setName(String value) {
        check();
        if (name.equals(value)) return this;
        name = requireText(value);
        changed("name");
        return this;
    }

    public Zone setPriority(int value) {
        check();
        if (priority == value) return this;
        priority = value;
        store.index.reorder(this);
        changed("priority");
        return this;
    }

    public Zone addTag(String tag) {
        check();
        if (tags.add(requireText(tag))) changed("tags");
        return this;
    }

    public Zone removeTag(String tag) {
        check();
        if (tags.remove(tag)) changed("tags");
        return this;
    }

    public Zone setBounds(int x, int y, int z, int x2, int y2, int z2) {
        check();
        var next = Bounds.between(x, y, z, x2, y2, z2);
        if (!bounds.equals(next) || !pieces.isEmpty() || shape != null) {
            shape = null;
            replace(next, List.of());
        }
        return this;
    }

    private void replace(Bounds next, List<Bounds> parts) {
        var index = store.index;
        if (!index.invalidate(bounds) || !index.invalidate(next)) store.revision++;
        boolean reindex = !ZoneIndex.sameCells(bounds, next);
        if (reindex) index.remove(this);
        bounds = next;
        pieces = parts;
        if (reindex) index.add(this);
        if (store.runtime != null) store.runtime.collisionChanged(this);
        changed("bounds");
    }

    private Zone translate(long dx, long dy, long dz) {
        if (dx != 0 || dy != 0 || dz != 0) {
            var next = bounds.move(dx, dy, dz);
            var parts = pieces.isEmpty() ? pieces : pieces.stream().map(piece -> piece.move(dx, dy, dz)).toList();
            if (shape != null) shape = shape.move(dx, dy, dz);
            replace(next, parts);
        }
        return this;
    }

    public Zone moveBy(int dx, int dy, int dz) {
        check();
        return translate(dx, dy, dz);
    }

    public Zone moveTo(int x, int y, int z) {
        check();
        var center = getCenter();
        return translate((long) x - center.getX(), (long) y - center.getY(), (long) z - center.getZ());
    }

    public boolean isFollowing() { return target != null; }
    public boolean isWaitingForTarget() { return waiting; }
    public String getFollowTargetUuid() { return target == null ? "" : target.toString(); }
    public Zone follow(Entity entity) { return follow(entity, 0, 0, 0); }
    public Zone follow(Entity entity, int dx, int dy, int dz) {
        check();
        if (!store.matches(entity.level()) || entity.isRemoved()) {
            throw new IllegalArgumentException("Follow target must be in the same level");
        }
        target = entity.getUUID();
        offsetX = dx;
        offsetY = dy;
        offsetZ = dz;
        store.followers.add(this);
        syncTarget(entity.isAlive() ? entity.blockPosition() : null);
        if (!removed) changed("follow");
        return this;
    }

    public Zone stopFollowing() {
        check();
        if (target == null) return this;
        store.followers.remove(this);
        target = null;
        waiting = false;
        refresh("follow");
        if (!removed) changed("follow");
        return this;
    }

    void updateTarget() {
        var entity = store.level.getEntity(target);
        syncTarget(entity != null && entity.isAlive() ? entity.blockPosition() : null);
    }

    void syncTarget(BlockPos pos) {
        if (pos != null) {
            try {
                moveTo(Math.addExact(pos.getX(), offsetX), Math.addExact(pos.getY(), offsetY), Math.addExact(pos.getZ(), offsetZ));
            } catch (ArithmeticException overflow) {
                // 偏移后超出整数坐标范围时暂停，保留上一次完整边界。
                pos = null;
            }
        }
        if (removed || target == null || waiting == (pos == null)) return;
        waiting = pos == null;
        refresh(waiting ? "targetMissing" : "targetFound");
    }

    public Zone expireAfter(long ticks) {
        check();
        store.schedule.schedule(this, "", ticks, false);
        return this;
    }
    public Zone clearExpiry() {
        check();
        store.schedule.cancel(this, "");
        return this;
    }
    public long getRemainingTicks() { return store.schedule.remaining(this, ""); }
    public Zone setTimer(String id, long ticks) {
        check();
        store.schedule.schedule(this, requireText(id), ticks, false);
        return this;
    }
    public Zone setInterval(String id, long ticks) {
        check();
        store.schedule.schedule(this, requireText(id), ticks, true);
        return this;
    }
    public boolean cancelTimer(String id) {
        check();
        return store.schedule.cancel(this, requireText(id));
    }
    public long getTimerRemaining(String id) { return store.schedule.remaining(this, requireText(id)); }
    public List<String> getTimerIds() { return store.schedule.names(this); }

    public boolean remove() { return remove("removed"); }

    boolean remove(String reason) {
        if (removed) return false;
        check();
        removed = true;
        store.remove(this, reason);
        return true;
    }

    // 脚本可以长期保留 NBT 引用，在世界保存时检查后续原地修改。
    public CompoundTag getPersistentData() {
        check();
        if (savedData == null) savedData = data.copy();
        return data;
    }

    public CompoundTag getPlayerData(Entity player) {
        return playerData(player.getUUID().toString());
    }

    public CompoundTag playerData(String playerUuid) {
        check();
        String key = UUID.fromString(playerUuid).toString();
        if (savedPlayers == null) savedPlayers = players.copy();
        if (!players.contains(key)) players.put(key, new CompoundTag());
        return players.getCompoundOrEmpty(key);
    }

    public int getInt(String key) { return data.getIntOr(key, 0); }
    public int increment(String key, int delta) {
        check();
        int next = Math.addExact(data.getIntOr(key, 0), delta);
        data.putInt(key, next);
        store.setDirty();
        return next;
    }

    boolean changed() {
        return (savedData != null && !savedData.equals(data)) || (savedPlayers != null && !savedPlayers.equals(players));
    }

    CompoundTag save() {
        var root = new CompoundTag();
        if (!templateExport) root.putBoolean("skipTemplate", true);
        store.schedule.save(this, root);
        if (parent != null && parent.persistent) root.putString("parent", parent.uuid);
        if (target != null) {
            root.putString("follow", target.toString());
            root.putInt("offsetX", offsetX);
            root.putInt("offsetY", offsetY);
            root.putInt("offsetZ", offsetZ);
        }
        if (!policy.isEmpty()) root.put("rules", policy.copy());
        if (!active) root.putBoolean("disabled", true);
        if (!discoveries.isEmpty()) root.put("discoveries", discoveries.copy());
        root.putString("id", id);
        root.putString("name", name);
        root.putInt("priority", priority);
        root.putLong("created", createdTime);
        root.putIntArray("bounds", bounds.encode());
        if (shape != null) root.put("shape", shape.save());
        if (origin != null) {
            root.putString("kind", origin.kind);
            root.putString("source", origin.source);
            root.putString("anchor", origin.anchor);
        }
        if (!pieces.isEmpty()) {
            int[] flat = new int[pieces.size() * 6];
            for (int i = 0; i < pieces.size(); i++) System.arraycopy(pieces.get(i).encode(), 0, flat, i * 6, 6);
            root.putIntArray("pieces", flat);
        }
        var flags = new CompoundTag();
        tags.forEach(tag -> flags.putBoolean(tag, true));
        root.put("tags", flags);
        root.put("data", data.copy());
        root.put("players", players.copy());
        if (savedData != null) savedData = data.copy();
        if (savedPlayers != null) savedPlayers = players.copy();
        return root;
    }
}
