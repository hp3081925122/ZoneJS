package com.hp.zonejs;

// 两端都包含在区域内，坐标表示方块位置。
public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public Bounds {
        if (minX > maxX || minY > maxY || minZ > maxZ) throw new IllegalArgumentException("Inverted zone bounds");
    }

    static Bounds between(int x, int y, int z, int x2, int y2, int z2) {
        return new Bounds(Math.min(x, x2), Math.min(y, y2), Math.min(z, z2),
                Math.max(x, x2), Math.max(y, y2), Math.max(z, z2));
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean intersects(Bounds other) {
        return minX <= other.maxX && maxX >= other.minX && minY <= other.maxY
                && maxY >= other.minY && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    double distanceSquared(int x, int y, int z) {
        double dx = (double) x - net.minecraft.util.Mth.clamp(x, minX, maxX);
        double dy = (double) y - net.minecraft.util.Mth.clamp(y, minY, maxY);
        double dz = (double) z - net.minecraft.util.Mth.clamp(z, minZ, maxZ);
        return dx * dx + dy * dy + dz * dz;
    }

    Bounds expand(int x, int y, int z) {
        return new Bounds(Math.subtractExact(minX, x), Math.subtractExact(minY, y), Math.subtractExact(minZ, z),
                Math.addExact(maxX, x), Math.addExact(maxY, y), Math.addExact(maxZ, z));
    }

    Bounds move(long dx, long dy, long dz) {
        return new Bounds(Math.toIntExact(minX + dx), Math.toIntExact(minY + dy), Math.toIntExact(minZ + dz),
                Math.toIntExact(maxX + dx), Math.toIntExact(maxY + dy), Math.toIntExact(maxZ + dz));
    }

    Bounds union(Bounds other) {
        return new Bounds(Math.min(minX, other.minX), Math.min(minY, other.minY), Math.min(minZ, other.minZ),
                Math.max(maxX, other.maxX), Math.max(maxY, other.maxY), Math.max(maxZ, other.maxZ));
    }

    static Bounds decode(int[] b, int i) {
        return new Bounds(b[i], b[i+1], b[i+2], b[i+3], b[i+4], b[i+5]);
    }

    int[] encode() { return new int[]{minX, minY, minZ, maxX, maxY, maxZ}; }
}
