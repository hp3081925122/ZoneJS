package com.hp.zonejs;

import dev.latvian.mods.kubejs.event.EventJS;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ZoneDefinitions extends EventJS {
    private final Map<String, Builder> definitions = new LinkedHashMap<>();

    public Builder create(String id) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Empty zone id");
        var builder = new Builder(id);
        if (definitions.putIfAbsent(id, builder) != null) throw new IllegalArgumentException("Duplicate zone id: " + id);
        return builder;
    }

    record Source(String type, String id) {}

    record Rule(String id, String name, int priority, Set<String> tags, String dimension,
                int dx, int dy, int dz, Bounds localBox, boolean pieces, Set<String> pieceTypes,
                boolean persistent, long lifetime, CompoundTag policy) {}

    Map<Source, List<Rule>> compile() {
        var rules = new HashMap<Source, List<Rule>>();
        for (var builder : definitions.values()) {
            if (builder.sources.isEmpty()) throw new IllegalArgumentException("Missing source for zone " + builder.id);
            var rule = new Rule(builder.id, builder.name, builder.priority, Set.copyOf(builder.tags), builder.dimension,
                    builder.dx, builder.dy, builder.dz, builder.localBox, builder.pieces, Set.copyOf(builder.pieceTypes), builder.persistent,
                    builder.lifetime, builder.policy.copy());
            for (var source : builder.sources) {
                if (rule.localBox != null && !source.type.equals("template")) {
                    throw new IllegalArgumentException("Local bounds require a template: " + builder.id);
                }
                if (rule.pieces && !(source.type.equals("structure") || source.type.equals("jigsaw"))) {
                    throw new IllegalArgumentException("Piece bounds require a structure or jigsaw pool: " + builder.id);
                }
                rules.computeIfAbsent(source, ignored -> new ArrayList<>()).add(rule);
            }
        }
        rules.replaceAll((key, value) -> List.copyOf(value));
        return Map.copyOf(rules);
    }

    public static final class Builder extends ZonePolicy<Builder> {
        @Override Builder self() { return this; }
        private final String id;
        private String name, dimension;
        private int priority, dx, dy, dz;
        private Bounds localBox;
        private boolean pieces;
        private boolean persistent = true;
        private long lifetime;
        private final Set<Source> sources = new LinkedHashSet<>();
        private final Set<String> tags = new LinkedHashSet<>();
        private final Set<String> pieceTypes = new LinkedHashSet<>();

        private Builder(String id) { this.id = name = id; }

        private Builder source(String type, String key) {
            sources.add(new Source(type, ResourceLocation.parse(key).toString()));
            return this;
        }

        public Builder structure(String key) { return source("structure", key); }
        public Builder template(String key) { return source("template", key); }

        // 只在启动阶段将相对文件路径转为原版模板编号，不扫描目录或读写模板文件。
        public Builder templateFile(String file) {
            return template(templateKey(file));
        }

        static String templateKey(String file) {
            String path = file.replace('\\', '/');
            if (!path.endsWith(".nbt")) throw new IllegalArgumentException("Expected a .nbt file: " + file);
            String key = path.substring(0, path.length() - 4);
            if (key.startsWith("data/") || key.startsWith("generated/")) {
                String[] parts = key.split("/", 4);
                // 1.20.1 使用复数目录，保留 1.21.1 脚本的数据包路径写法。
                if (parts.length != 4 || !(parts[2].equals("structures") || parts[0].equals("data") && parts[2].equals("structure"))
                        || parts[1].contains(":") || parts[3].contains(":")) {
                    throw new IllegalArgumentException("Invalid structure template path: " + file);
                }
                key = parts[1] + ":" + parts[3];
            }
            if (key.indexOf(':') <= 0) throw new IllegalArgumentException("Missing template namespace: " + file);
            for (String part : key.substring(key.indexOf(':') + 1).split("/", -1)) {
                if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                    throw new IllegalArgumentException("Invalid structure template path: " + file);
                }
            }
            return ResourceLocation.parse(key).toString();
        }

        public Builder localBox(int x, int y, int z, int x2, int y2, int z2) {
            var box = Bounds.between(x, y, z, x2, y2, z2);
            if (box.minX() < -30000000 || box.minY() < -30000000 || box.minZ() < -30000000
                    || box.maxX() > 30000000 || box.maxY() > 30000000 || box.maxZ() > 30000000) {
                throw new IllegalArgumentException("Local bounds exceed the supported coordinate range: " + id);
            }
            localBox = box;
            return this;
        }

        public Builder jigsaw(String pool) { return source("jigsaw", pool); }
        public Builder feature(String key) { return source("feature", key); }
        public Builder dimension(String key) { dimension = ResourceLocation.parse(key).toString(); return this; }
        public Builder priority(int value) { priority = value; return this; }
        public Builder persistent(boolean value) { persistent = value; return this; }
        public Builder expireAfter(long ticks) {
            if (ticks <= 0) throw new IllegalArgumentException("Zone lifetime must be positive");
            lifetime = ticks;
            return this;
        }

        public Builder name(String value) {
            if (value == null || value.isBlank()) throw new IllegalArgumentException("Empty zone name");
            name = value;
            return this;
        }

        public Builder tag(String value) {
            if (value == null || value.isBlank()) throw new IllegalArgumentException("Empty zone tag");
            tags.add(value);
            return this;
        }

        public Builder expand(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x > 30000000 || y > 30000000 || z > 30000000) {
                throw new IllegalArgumentException("Zone expansion must be between 0 and 30000000");
            }
            dx = x;
            dy = y;
            dz = z;
            return this;
        }

        public Builder bounds(String mode) {
            pieces = switch (mode) {
                case "structure" -> false;
                case "pieces" -> true;
                default -> throw new IllegalArgumentException("Unknown zone bounds mode: " + mode);
            };
            if (!pieces) pieceTypes.clear();
            return this;
        }

        public Builder piece(String key) {
            pieces = true;
            pieceTypes.add(ResourceLocation.parse(key).toString());
            return this;
        }
    }

    public static final class Generated extends EventJS {
        public final ServerLevel level;
        public final Zone zone;

        Generated(ServerLevel level, Zone zone) {
            this.level = level;
            this.zone = zone;
        }
    }
}
