package com.hp.zonejs;

import net.minecraft.nbt.CompoundTag;

import java.util.Arrays;
import java.util.List;

// 形状是按方块坐标计算的不可变快照。组合节点只引用其他快照，不持有区域或维度。
public final class ZoneShape {
    private static final int OUT = 0, IN = -1, X = 1, Y = 2, Z = 4;
    private final String type;
    private final Bounds bounds;
    private final int[] points;
    private final ZoneShape left, right;
    private final int depth, nodes;

    private ZoneShape(String type, Bounds bounds, int[] points, ZoneShape left, ZoneShape right) {
        this.type = type;
        this.bounds = bounds;
        this.points = points;
        this.left = left;
        this.right = right;
        depth = left == null ? 1 : 1 + Math.max(left.depth, right.depth);
        nodes = left == null ? 1 : 1 + left.nodes + right.nodes;
        if (depth > 24 || nodes > 8191) throw new IllegalArgumentException("Zone shape is too complex");
    }

    public String getType() { return type; }
    public Bounds getBounds() { return bounds; }

    boolean guides(List<ZonePreview.Guide> result, boolean cut) {
        if (left != null) {
            return left.guides(result,cut) && right.guides(result,cut ^ type.equals("difference"));
        }
        if (result.size() >= ZonePreview.MAX_GUIDES) return false;
        result.add(new ZonePreview.Guide(type, bounds, cut, points == null ? List.of() : Arrays.stream(points).boxed().toList()));
        return true;
    }

    static ZoneShape box(Bounds b) { return new ZoneShape("box", b, null, null, null); }

    static ZoneShape pieces(List<Bounds> boxes, int from, int to) {
        if (to - from == 1) return box(boxes.get(from));
        int mid = (from + to) >>> 1;
        return pieces(boxes, from, mid).union(pieces(boxes, mid, to));
    }

    static ZoneShape round(int x, int y, int z, int radius, int top, boolean sphere) {
        if (radius < 0 || radius > 30000000) throw new IllegalArgumentException("Invalid radius");
        var b = Bounds.between(x, y, z, x, sphere ? y : top, z).expand(radius, sphere ? radius : 0, radius);
        return new ZoneShape(sphere ? "sphere" : "cylinder", b, null, null, null);
    }

    static ZoneShape polygon(int bottom, int top, int[] vertices) {
        if (vertices == null || vertices.length < 6 || vertices.length > 512 || vertices.length % 2 != 0) {
            throw new IllegalArgumentException("Expected 3 to 256 pairs of X/Z coordinates");
        }
        int[] p = vertices.clone();
        int minX = p[0], maxX = p[0], minZ = p[1], maxZ = p[1];
        long area = 0;
        for (int i = 0; i < p.length; i += 2) {
            int j = (i + 2) % p.length;
            if (p[i] == p[j] && p[i+1] == p[j+1]) throw new IllegalArgumentException("Duplicate polygon vertex");
            minX = Math.min(minX, p[i]);
            minZ = Math.min(minZ, p[i+1]);
            maxX = Math.max(maxX, p[i]);
            maxZ = Math.max(maxZ, p[i+1]);
            area += (long) p[i] * p[j+1] - (long) p[j] * p[i+1];
        }
        if (area == 0 || (long) maxX - minX > 60000000 || (long) maxZ - minZ > 60000000) {
            throw new IllegalArgumentException("Degenerate or oversized polygon");
        }
        for (int i = 0; i < p.length; i += 2) {
            int j = (i + 2) % p.length;
            for (int k = i + 4; k < p.length; k += 2) {
                int m = (k + 2) % p.length;
                if (m != i && crossing(p[i], p[i+1], p[j], p[j+1], p[k], p[k+1], p[m], p[m+1])) {
                    throw new IllegalArgumentException("Self-intersecting polygon");
                }
            }
        }
        return new ZoneShape("polygon", Bounds.between(minX, bottom, minZ, maxX, top, maxZ), p, null, null);
    }

    private static long side(int ax, int az, int bx, int bz, int x, int z) {
        return ((long) bx - ax) * ((long) z - az) - ((long) bz - az) * ((long) x - ax);
    }

    private static boolean crossing(int ax, int az, int bx, int bz, int cx, int cz, int dx, int dz) {
        if (Math.max(ax,bx) < Math.min(cx,dx) || Math.max(cx,dx) < Math.min(ax,bx)
                || Math.max(az,bz) < Math.min(cz,dz) || Math.max(cz,dz) < Math.min(az,bz)) return false;
        return Long.signum(side(ax,az,bx,bz,cx,cz)) * Long.signum(side(ax,az,bx,bz,dx,dz)) <= 0
                && Long.signum(side(cx,cz,dx,dz,ax,az)) * Long.signum(side(cx,cz,dx,dz,bx,bz)) <= 0;
    }

    private boolean insidePolygon(int x, int z) {
        boolean inside = false;
        for (int i = 0, j = points.length - 2; i < points.length; j = i, i += 2) {
            int ax = points[j], az = points[j+1], bx = points[i], bz = points[i+1];
            long d = side(ax,az,bx,bz,x,z);
            if (d == 0 && x >= Math.min(ax,bx) && x <= Math.max(ax,bx) && z >= Math.min(az,bz) && z <= Math.max(az,bz)) return true;
            if ((az > z) != (bz > z) && (d > 0) == (bz > az)) inside = !inside;
        }
        return inside;
    }

    public ZoneShape union(ZoneShape other) {
        return new ZoneShape("union", bounds.union(other.bounds), null, this, other);
    }

    public ZoneShape subtract(ZoneShape other) {
        if (!bounds.intersects(other.bounds)) return this;
        var result = new ZoneShape("difference", bounds, null, this, other);
        if (coveredBy(other) || !result.overlaps(bounds)) throw new IllegalArgumentException("Empty zone difference");
        return result;
    }

    private boolean coveredBy(ZoneShape other) {
        if (same(other)) return true;
        if (type.equals("union")) return left.coveredBy(other) && right.coveredBy(other);
        if (!type.equals(other.type) || !(type.equals("sphere") || type.equals("cylinder"))) return false;
        long gap = other.radius() - radius();
        if (gap < 0 || bounds.minY() < other.bounds.minY() || bounds.maxY() > other.bounds.maxY()) return false;
        double dx = (long) bounds.minX() - other.bounds.minX() - gap;
        double dz = (long) bounds.minZ() - other.bounds.minZ() - gap;
        double dy = type.equals("sphere") ? (long) bounds.minY() - other.bounds.minY() - gap : 0;
        return dx*dx + dy*dy + dz*dz <= gap*gap;
    }

    private boolean same(ZoneShape other) {
        return this == other || type.equals(other.type) && bounds.equals(other.bounds) && Arrays.equals(points, other.points)
                && (left == null || left.same(other.left) && right.same(other.right));
    }

    private long radius() { return ((long) bounds.maxX() - bounds.minX()) / 2; }

    public boolean contains(int x, int y, int z) {
        if (!bounds.contains(x, y, z)) return false;
        if (left != null) return type.equals("union") ? left.contains(x,y,z) || right.contains(x,y,z)
                : left.contains(x,y,z) && !right.contains(x,y,z);
        if (points != null) return insidePolygon(x,z);
        if (type.equals("box")) return true;
        long r = radius(), dx = (long) x - bounds.minX() - r, dz = (long) z - bounds.minZ() - r;
        long dy = type.equals("sphere") ? (long) y - bounds.minY() - r : 0;
        return dx*dx + dy*dy + dz*dz <= r*r;
    }

    private boolean touchesEdge(Bounds b) {
        for (int i = 0, j = points.length - 2; i < points.length; j = i, i += 2) {
            int x = points[j], z = points[j+1], a = points[i], c = points[i+1];
            if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ()
                    || crossing(x,z,a,c,b.minX(),b.minZ(),b.maxX(),b.minZ())
                    || crossing(x,z,a,c,b.minX(),b.maxZ(),b.maxX(),b.maxZ())
                    || crossing(x,z,a,c,b.minX(),b.minZ(),b.minX(),b.maxZ())
                    || crossing(x,z,a,c,b.maxX(),b.minZ(),b.maxX(),b.maxZ())) return true;
        }
        return false;
    }

    // 返回整盒在内、整盒在外，或仍需细分的轴。柱体及多边形不沿无关的高度反复细分。
    private int classify(Bounds b) {
        if (!bounds.intersects(b)) return OUT;
        if (left != null) {
            boolean add = type.equals("union");
            int a = left.classify(b);
            if (a == (add ? IN : OUT)) return a;
            int c = right.classify(b);
            if (!add && c <= 0) c = c == IN ? OUT : IN;
            if (c == (add ? IN : OUT)) return c;
            if (a <= 0) return c;
            return c <= 0 ? a : a | c;
        }
        int mask = 0;
        if (b.minX() < bounds.minX() || b.maxX() > bounds.maxX()) mask |= X;
        if (b.minY() < bounds.minY() || b.maxY() > bounds.maxY()) mask |= Y;
        if (b.minZ() < bounds.minZ() || b.maxZ() > bounds.maxZ()) mask |= Z;
        if (type.equals("box")) return mask == 0 ? IN : mask;
        if (points != null) {
            if ((b.minX() != b.maxX() || b.minZ() != b.maxZ()) && touchesEdge(b)) return mask | X | Z;
            return !insidePolygon(b.minX(),b.minZ()) ? OUT : mask == 0 ? IN : mask;
        }
        boolean sphere = type.equals("sphere");
        long r = radius();
        int cx = (int) (bounds.minX()+r), cy = sphere ? (int) (bounds.minY()+r) : b.minY(), cz = (int) (bounds.minZ()+r);
        if (b.distanceSquared(cx,cy,cz) > r*r) return OUT;
        if (mask == 0) {
            long dx = Math.max((long) cx-b.minX(), (long) b.maxX()-cx);
            long dy = sphere ? Math.max((long) cy-b.minY(), (long) b.maxY()-cy) : 0;
            long dz = Math.max((long) cz-b.minZ(), (long) b.maxZ()-cz);
            if (dx*dx + dy*dy + dz*dz <= r*r) return IN;
        }
        return mask | X | Z | (sphere ? Y : 0);
    }

    public boolean intersects(ZoneShape other) {
        if (!bounds.intersects(other.bounds)) return false;
        if (type.equals("difference") && other.coveredBy(right) || other.type.equals("difference") && coveredBy(other.right)) return false;
        return search(clip(other.bounds), other, 0, 0, 0, Double.POSITIVE_INFINITY, true, null) == 0;
    }

    private Bounds clip(Bounds b) {
        return new Bounds(Math.max(b.minX(), bounds.minX()), Math.max(b.minY(), bounds.minY()), Math.max(b.minZ(), bounds.minZ()),
                Math.min(b.maxX(), bounds.maxX()), Math.min(b.maxY(), bounds.maxY()), Math.min(b.maxZ(), bounds.maxZ()));
    }

    boolean overlaps(Bounds b) {
        return bounds.intersects(b) && search(clip(b), null, 0,0,0, Double.POSITIVE_INFINITY, true, null) == 0;
    }

    double distanceSquared(int x, int y, int z) {
        if (type.equals("union")) return Math.min(left.distanceSquared(x,y,z), right.distanceSquared(x,y,z));
        if (contains(x,y,z)) return 0;
        boolean hole = type.equals("difference") && right.contains(x,y,z);
        ZoneShape round = hole ? right : type.equals("difference") ? left : this;
        return search(bounds, null, x,y,z, Double.POSITIVE_INFINITY, false, round.radial(x,y,z,hole));
    }

    // 将查询点沿半径投影到边界。到任意可行方块的距离平方至少为径向距离平方
    // 加上投影点到该方块的距离平方乘以原点距与半径之比。差集外侧最小整数半径平方为 r²+1。
    private record Radial(double x, double y, double z, double factor, double base, boolean cylinder, Bounds hole) {
        double lower(Bounds box) {
            if (hole != null && cylinder && (box.minY() < hole.minY() || box.maxY() > hole.maxY())) return 0;
            if (factor == 0) return base;
            double dx = x - net.minecraft.util.Mth.clamp(x, box.minX(), box.maxX());
            double dy = cylinder ? 0 : y - net.minecraft.util.Mth.clamp(y, box.minY(), box.maxY());
            double dz = z - net.minecraft.util.Mth.clamp(z, box.minZ(), box.maxZ());
            double value = base + factor * (dx*dx + dy*dy + dz*dz);
            // 方块距离平方为整数，向下留出投影和平方根的舍入误差。
            return Math.ceil(value - Math.max(0.00001, value * 1e-10));
        }
    }

    private Radial radial(int x, int y, int z, boolean hole) {
        boolean cylinder = type.equals("cylinder");
        if (!cylinder && !type.equals("sphere")) return null;
        long r = radius();
        double cx = bounds.minX()+r, cy = cylinder ? y : bounds.minY()+r, cz = bounds.minZ()+r;
        double dx = x-cx, dy = y-cy, dz = z-cz;
        double length = Math.sqrt(dx*dx + dy*dy + dz*dz);
        double radius = Math.sqrt(r*r + (hole ? 1 : 0));
        if (radius == 0 || !hole && length <= radius) return null;
        // 正中心可直接使用整数下界，超大半径时也不能在舍入保护中丢掉一个方块距离平方。
        if (length == 0) return new Radial(cx,cy,cz,0,r*r+1,cylinder,bounds);
        double scale = radius/length;
        return new Radial(cx+dx*scale,cy+dy*scale,cz+dz*scale,length/radius,
                (length-radius)*(length-radius),cylinder,hole ? bounds : null);
    }

    // 按包围盒距离剪枝，先搜索较近的一半。只有存在性查询可以在首次命中时直接返回。
    private double search(Bounds b, ZoneShape other, int x, int y, int z, double best, boolean any, Radial radial) {
        double lower = any ? 0 : b.distanceSquared(x,y,z);
        if (lower >= best) return best;
        int px = net.minecraft.util.Mth.clamp(x, b.minX(), b.maxX()), py = net.minecraft.util.Mth.clamp(y, b.minY(), b.maxY()), pz = net.minecraft.util.Mth.clamp(z, b.minZ(), b.maxZ());
        if (contains(px,py,pz) && (other == null || other.contains(px,py,pz))) return lower;
        if (radial != null) {
            lower = Math.max(lower, radial.lower(b));
            if (lower >= best) return best;
        }
        int a = classify(b);
        if (a == OUT) return best;
        int c = other == null ? IN : other.classify(b);
        if (c == OUT) return best;
        int mask = Math.max(0,a) | Math.max(0,c);
        long dx = (mask & X) == 0 ? 0 : (long) b.maxX()-b.minX();
        long dy = (mask & Y) == 0 ? 0 : (long) b.maxY()-b.minY();
        long dz = (mask & Z) == 0 ? 0 : (long) b.maxZ()-b.minZ();
        if ((dx | dy | dz) == 0) return best;
        Bounds first, second;
        boolean reverse;
        if (dx >= dy && dx >= dz) {
            int m = (int) (b.minX() + dx/2);
            first = new Bounds(b.minX(),b.minY(),b.minZ(),m,b.maxY(),b.maxZ());
            second = new Bounds(m+1,b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ());
            reverse = x > m;
        } else if (dy >= dz) {
            int m = (int) (b.minY() + dy/2);
            first = new Bounds(b.minX(),b.minY(),b.minZ(),b.maxX(),m,b.maxZ());
            second = new Bounds(b.minX(),m+1,b.minZ(),b.maxX(),b.maxY(),b.maxZ());
            reverse = y > m;
        } else {
            int m = (int) (b.minZ() + dz/2);
            first = new Bounds(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),m);
            second = new Bounds(b.minX(),b.minY(),m+1,b.maxX(),b.maxY(),b.maxZ());
            reverse = z > m;
        }
        best = search(reverse ? second : first, other, x,y,z,best,any,radial);
        return best == lower ? best : search(reverse ? first : second, other, x,y,z,best,any,radial);
    }

    ZoneShape move(long dx, long dy, long dz) {
        int[] shifted = points == null ? null : points.clone();
        if (shifted != null) {
            for (int i = 0; i < shifted.length; i += 2) {
                shifted[i] = Math.toIntExact(shifted[i] + dx);
                shifted[i+1] = Math.toIntExact(shifted[i+1] + dz);
            }
        }
        return new ZoneShape(type, bounds.move(dx,dy,dz), shifted, left == null ? null : left.move(dx,dy,dz),
                right == null ? null : right.move(dx,dy,dz));
    }

    ZoneShape transform(ZoneTemplate.Transform placement) {
        int[] vertices = null;
        if (points != null) {
            vertices = new int[points.length];
            for (int i = 0; i < points.length; i += 2) {
                vertices[i] = placement.x(points[i], points[i+1]);
                vertices[i+1] = placement.z(points[i], points[i+1]);
            }
        }
        return new ZoneShape(type, placement.box(bounds), vertices,
                left == null ? null : left.transform(placement), right == null ? null : right.transform(placement));
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("type",type);
        tag.putIntArray("bounds",bounds.encode());
        if (points != null) tag.putIntArray("vertices",points);
        if (left != null) {
            tag.put("left",left.save());
            tag.put("right",right.save());
        }
        return tag;
    }

    static ZoneShape read(CompoundTag tag, int depth) {
        if (depth > 24) throw new IllegalArgumentException("Invalid zone shape depth");
        var b = Bounds.decode(tag.getIntArray("bounds"),0);
        var type = tag.getString("type");
        var shape = switch (type) {
            case "box" -> box(b);
            case "sphere", "cylinder" -> {
                int r = Math.toIntExact(((long) b.maxX()-b.minX()) / 2);
                boolean sphere = type.equals("sphere");
                yield round(b.minX()+r, sphere ? b.minY()+r : b.minY(), b.minZ()+r, r, b.maxY(), sphere);
            }
            case "polygon" -> polygon(b.minY(), b.maxY(), tag.getIntArray("vertices"));
            case "union", "difference" -> {
                var a = read(tag.getCompound("left"), depth+1);
                var c = read(tag.getCompound("right"), depth+1);
                yield new ZoneShape(type, type.equals("union") ? a.bounds.union(c.bounds) : a.bounds,null,a,c);
            }
            default -> throw new IllegalArgumentException("Unknown zone shape: " + type);
        };
        if (!b.equals(shape.bounds)) throw new IllegalArgumentException("Invalid zone shape bounds");
        return shape;
    }
}
