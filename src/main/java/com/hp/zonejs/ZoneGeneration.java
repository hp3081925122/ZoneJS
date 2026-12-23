package com.hp.zonejs;

import com.hp.zonejs.ZoneDefinitions.Rule;
import com.hp.zonejs.ZoneDefinitions.Source;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ZoneGeneration {
    private static final Logger LOGGER = LogUtils.getLogger();
    static volatile Map<Source, List<Rule>> rules = Map.of();

    public interface NamedTemplate {
        void zonejs$identify(ResourceLocation name);
    }

    public static boolean enabled() { return !rules.isEmpty(); }

    private static Bounds box(BoundingBox b) {
        return new Bounds(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    public static boolean structure(WorldGenLevel world, StructureStart start) {
        if (!enabled() || !start.isValid()) return false;
        var id = world.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
        if (id == null) return false;
        var source = new Source("structure", id.toString());
        if (!rules.containsKey(source)) return false;
        var chunk = start.getChunkPos();
        place(world.getLevel(), source, chunk.x + "," + chunk.z, box(start.getBoundingBox()), start.getPieces(), null);
        return true;
    }

    public static void jigsaw(ServerLevel level, ResourceLocation pool, BlockPos pos, PiecesContainer parts) {
        var source = new Source("jigsaw", pool.toString());
        if (!rules.containsKey(source) || parts.isEmpty()) return;
        LOGGER.debug("ZoneJS jigsaw pool {} at {} placed {} pieces", pool, pos, parts.pieces().size());
        place(level, source, anchor(pos), box(parts.calculateBoundingBox()), parts.pieces(), null);
    }

    public static boolean tracksTemplate(ResourceLocation name) {
        return enabled() && rules.containsKey(new Source("template", name.toString()));
    }

    public static void template(ServerLevel level, ResourceLocation name, BoundingBox bounds,
                                BlockPos origin, StructurePlaceSettings settings) {
        var source = new Source("template", name.toString());
        var box = box(bounds);
        place(level, source, box.minX() + "," + box.minY() + "," + box.minZ() + ","
                + box.maxX() + "," + box.maxY() + "," + box.maxZ(), box, List.of(),
                ZoneTemplate.Transform.placement(origin, settings));
    }

    private static String anchor(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static void feature(ServerLevel level, ResourceLocation id, BlockPos pos) {
        var source = new Source("feature", id.toString());
        if (!rules.containsKey(source)) return;
        var bounds = new Bounds(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
        place(level, source, anchor(pos), bounds, List.of(), null);
    }

    private static void place(ServerLevel level, Source source, String anchor, Bounds whole, List<StructurePiece> pieces,
                              ZoneTemplate.Transform transform) {
        var server = level.getServer();
        if (server.isStopped()) return;
        for (var rule : rules.getOrDefault(source, List.of())) {
            if (rule.dimension() != null && !rule.dimension().equals(level.dimension().location().toString())) continue;
            // 整体模板沿用旧存档的去重键。局部区域还需要区分同一外框下的不同朝向。
            var local = rule.localBox();
            var bounds = local == null ? whole : transform.box(local);
            var origin = new Zone.Origin(rule.id(), source.type(), source.id(), local == null ? anchor : transform.anchor());
            var parts = new ArrayList<Bounds>();
            if (rule.pieces()) {
                for (var piece : pieces) {
                    if (!rule.pieceTypes().isEmpty()) {
                        var type = BuiltInRegistries.STRUCTURE_PIECE.getKey(piece.getType());
                        if (type == null || !rule.pieceTypes().contains(type.toString())) continue;
                    }
                    parts.add(box(piece.getBoundingBox()).expand(rule.dx(), rule.dy(), rule.dz()));
                }
                if (parts.isEmpty()) continue;
            }
            // 不把世界生成线程中的结构对象或可变包围盒交给脚本。
            var snapshot = List.copyOf(parts);
            // 指令也延后结算，避免从放置循环中直接重入脚本。
            server.tell(new TickTask(server.getTickCount(), () -> {
                if (server.isStopped() || server.getLevel(level.dimension()) != level) return;
                var zone = apply(ZoneStore.of(level), rule, origin, bounds, snapshot, level.getGameTime());
                if (zone != null && !zone.isRemoved() && ZonePlugin.GENERATED.hasListeners()) {
                    ZonePlugin.GENERATED.post(dev.latvian.mods.kubejs.script.ScriptType.SERVER, new ZoneDefinitions.Generated(level, zone));
                }
            }));
        }
    }

    static Zone apply(ZoneStore store, Rule rule, Zone.Origin origin, Bounds whole, List<Bounds> parts, long time) {
        Bounds bounds = rule.pieces() ? parts.stream().reduce(Bounds::union).orElseThrow()
                : whole.expand(rule.dx(), rule.dy(), rule.dz());
        Zone zone = store.generate(origin, bounds, parts, time);
        if (zone != null) {
            zone.configure(rule);
            if (store.runtime != null) store.runtime.signal(ZoneSignal.CREATED, zone, origin.kind());
        }
        return zone;
    }
}
