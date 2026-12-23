package com.hp.zonejs;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

// 结构只携带局部坐标和可复制的定义数据，不能直接使用世界存档中的区域记录。
public final class ZoneTemplate {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String KEY = "zonejs:zones";
    private final String token;
    private final List<Entry> entries;

    private ZoneTemplate(String token, List<Entry> entries) {
        this.token = token;
        this.entries = List.copyOf(entries);
    }

    // 用原版变换局部原点和两根单位轴，保留镜像、旋转顺序及非零旋转中心。
    record Transform(int ox, int oy, int oz, int xx, int xz, int zx, int zz) {
        static Transform placement(BlockPos origin, StructurePlaceSettings settings) {
            var mirror = settings.getMirror();
            var rotation = settings.getRotation();
            var pivot = settings.getRotationPivot();
            var p = StructureTemplate.transform(BlockPos.ZERO, mirror, rotation, pivot);
            var a = StructureTemplate.transform(new BlockPos(1,0,0), mirror, rotation, pivot);
            var b = StructureTemplate.transform(new BlockPos(0,0,1), mirror, rotation, pivot);
            return new Transform(Math.addExact(origin.getX(),p.getX()), origin.getY(), Math.addExact(origin.getZ(),p.getZ()),
                    a.getX()-p.getX(), b.getX()-p.getX(), a.getZ()-p.getZ(), b.getZ()-p.getZ());
        }

        int x(int x, int z) { return Math.toIntExact(ox + (long) xx*x + (long) xz*z); }
        int z(int x, int z) { return Math.toIntExact(oz + (long) zx*x + (long) zz*z); }

        Bounds box(Bounds b) {
            return Bounds.between(x(b.minX(),b.minZ()), Math.addExact(oy,b.minY()), z(b.minX(),b.minZ()),
                    x(b.maxX(),b.maxZ()), Math.addExact(oy,b.maxY()), z(b.maxX(),b.maxZ()));
        }

        String anchor() { return ox + "," + oy + "," + oz + "/" + xx + "," + xz + "," + zx + "," + zz; }
    }

    static CompoundTag portableRules(CompoundTag policy) {
        var result = policy.copy();
        for (String key : policy.keySet()) if (key.startsWith("trust:")) result.remove(key);
        return result;
    }

    record Entry(String id, String name, int priority, boolean active, int parent, Bounds bounds,
                 List<Bounds> pieces, ZoneShape shape, List<String> tags, CompoundTag rules, CompoundTag data) {
        Entry transform(Transform t) {
            return new Entry(id,name,priority,active,parent,t.box(bounds),
                    pieces.stream().map(t::box).toList(), shape == null ? null : shape.transform(t),tags,rules,data);
        }

        CompoundTag write() {
            var tag = new CompoundTag();
            tag.putString("id",id);
            tag.putString("name",name);
            tag.putInt("priority",priority);
            tag.putInt("parent",parent);
            if (!active) tag.putBoolean("disabled",true);
            tag.putIntArray("bounds",bounds.encode());
            if (shape != null) tag.put("shape",shape.save());
            if (!pieces.isEmpty()) {
                int[] values = new int[pieces.size()*6];
                for (int i = 0; i < pieces.size(); i++) System.arraycopy(pieces.get(i).encode(),0,values,i*6,6);
                tag.putIntArray("pieces",values);
            }
            var labels = new CompoundTag();
            tags.forEach(label -> labels.putBoolean(label,true));
            tag.put("tags",labels);
            tag.put("rules",rules.copy());
            tag.put("data",data.copy());
            return tag;
        }

        static Entry read(CompoundTag tag, int index, Bounds volume) {
            String id = tag.getStringOr("id", ""), name = tag.getStringOr("name", "");
            int parent = tag.getIntOr("parent", 0);
            int[] raw = tag.getIntArray("bounds").orElseGet(() -> new int[0]);
            if (id.isBlank() || name.isBlank() || !tag.contains("parent") || parent < -1 || parent >= index || raw.length != 6) {
                throw new IllegalArgumentException("Invalid template zone at index " + index);
            }
            var bounds = Bounds.decode(raw,0);
            var shape = tag.contains("shape") ? ZoneShape.read(tag.getCompoundOrEmpty("shape"),1) : null;
            var flat = tag.getIntArray("pieces").orElseGet(() -> new int[0]);
            if (!encloses(volume,bounds) || flat.length % 6 != 0 ||
                    shape != null && (!shape.getBounds().equals(bounds) || flat.length != 0)) {
                throw new IllegalArgumentException("Invalid template zone bounds at index " + index);
            }
            var parts = new ArrayList<Bounds>();
            for (int i = 0; i < flat.length; i += 6) {
                var piece = Bounds.decode(flat,i);
                if (!encloses(bounds,piece)) throw new IllegalArgumentException("Piece outside template zone");
                parts.add(piece);
            }
            return new Entry(id,name,tag.getIntOr("priority", 0),!tag.getBooleanOr("disabled", false),parent,bounds,
                    List.copyOf(parts),shape,List.copyOf(tag.getCompoundOrEmpty("tags").keySet()),
                    portableRules(tag.getCompoundOrEmpty("rules")),tag.getCompoundOrEmpty("data").copy());
        }
    }

    private static boolean encloses(Bounds outer, Bounds inner) {
        return outer.contains(inner.minX(),inner.minY(),inner.minZ()) && outer.contains(inner.maxX(),inner.maxY(),inner.maxZ());
    }

    public static ZoneTemplate capture(ServerLevel level, BlockPos start, Vec3i size) {
        if (!level.getServer().isSameThread()) return null;
        var end = start.offset(size).offset(-1,-1,-1);
        return capture(ZoneStore.of(level),Bounds.between(start.getX(),start.getY(),start.getZ(),end.getX(),end.getY(),end.getZ()));
    }

    static ZoneTemplate capture(ZoneStore store, Bounds volume) {
        store.check();
        var candidates = store.index.intersecting(volume);
        candidates.removeIf(zone -> !zone.isPersistent() || !zone.isTemplateExportEnabled() || !encloses(volume,zone.getBounds()));
        if (candidates.isEmpty()) return null;
        var local = new Transform(-volume.minX(),-volume.minY(),-volume.minZ(),1,0,0,1);
        // 父级先于子级写入。未随模板导出的父级不会形成悬空引用。
        var ordered = new ArrayList<Zone>();
        for (var zone : candidates) if (!candidates.contains(zone.getParent())) ordered.add(zone);
        ordered.sort(Zone.ORDER);
        var indices = new HashMap<Zone,Integer>();
        var entries = new ArrayList<Entry>();
        for (int i = 0; i < ordered.size(); i++) {
            var zone = ordered.get(i);
            indices.put(zone,i);
            entries.add(zone.snapshot(indices.getOrDefault(zone.getParent(),-1)).transform(local));
            for (var child : zone.getChildren()) if (candidates.contains(child)) ordered.add(child);
        }
        return new ZoneTemplate(UUID.randomUUID().toString(),entries);
    }

    public static void write(ZoneTemplate snapshot, CompoundTag root) {
        if (snapshot == null) {
            root.remove(KEY);
            return;
        }
        var tag = new CompoundTag();
        tag.putInt("version",1);
        tag.putString("token",snapshot.token);
        var entries = new CompoundTag();
        for (int i = 0; i < snapshot.entries.size(); i++) {
            entries.put(Integer.toString(i), snapshot.entries.get(i).write());
        }
        tag.put("entries",entries);
        root.put(KEY,tag);
    }

    public static ZoneTemplate read(CompoundTag root, Vec3i size) {
        if (!root.contains(KEY)) return null;
        try {
            var tag = root.getCompoundOrEmpty(KEY);
            if (tag.getIntOr("version", 0) != 1) throw new IllegalArgumentException("Unknown embedded zone format");
            String token = UUID.fromString(tag.getStringOr("token", "")).toString();
            var entries = tag.getCompoundOrEmpty("entries");
            var volume = new Bounds(0,0,0,size.getX()-1,size.getY()-1,size.getZ()-1);
            var parsed = new ArrayList<Entry>();
            for (int i = 0; i < entries.keySet().size(); i++) {
                parsed.add(Entry.read(entries.getCompoundOrEmpty(Integer.toString(i)),i,volume));
            }
            return parsed.isEmpty() ? null : new ZoneTemplate(token,parsed);
        } catch (RuntimeException error) {
            LOGGER.warn("Ignoring invalid embedded zones in structure template",error);
            return null;
        }
    }

    public void placed(ServerLevel level, Identifier id, BlockPos origin, StructurePlaceSettings settings) {
        var server = level.getServer();
        if (server.isStopped()) return;
        var transform = Transform.placement(origin,settings);
        String source = id == null ? "zonejs:anonymous/" + token : id.toString();
        // 分区块生成时可能从多个工作线程提交同一模板。只在主线程修改索引、去重并调用脚本。
        server.schedule(new TickTask(server.getTickCount(), () -> {
            if (server.isStopped() || server.getLevel(level.dimension()) != level) return;
            var created = restore(ZoneStore.of(level),source,transform,level.getGameTime());
            for (var zone : created) {
                if (zone.isRemoved()) continue;
                ZoneSignal.CREATED.post(level,zone,null,0,"embedded",zone.getPlayerCount());
                if (!zone.isRemoved() && ZonePlugin.GENERATED.hasListeners()) {
                    ZonePlugin.GENERATED.post(new ZoneDefinitions.Generated(level,zone));
                }
            }
        }));
    }

    List<Zone> restore(ZoneStore store, String source, Transform transform, long time) {
        store.check();
        String anchor = transform.anchor() + "/";
        var restored = new Zone[entries.size()];
        var targets = new Zone.Origin[entries.size()];
        var prepared = new Entry[entries.size()];
        // 所有坐标都先转换完成，避免异常造成只导入半棵区域树。
        try {
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                targets[i] = new Zone.Origin(entry.id(),"embedded",source,anchor+i);
                restored[i] = store.byOrigin(targets[i]);
                if (restored[i] == null) prepared[i] = entry.transform(transform);
            }
        } catch (ArithmeticException overflow) {
            LOGGER.warn("Embedded coordinates overflow for template {} at {}",source,anchor);
            return List.of();
        }
        var created = new ArrayList<Zone>();
        for (int i = 0; i < entries.size(); i++) {
            var entry = prepared[i];
            if (entry == null) continue;
            var zone = store.generate(targets[i],entry.bounds(),entry.pieces(),time);
            zone.restoreTemplate(entry,entry.parent() < 0 ? null : restored[entry.parent()]);
            restored[i] = zone;
            created.add(zone);
        }
        return created;
    }
}
