package com.hp.zonejs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.concurrent.ThreadLocalRandom;

final class ZoneLocations {
    private static boolean unsafe(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY) || state.is(Blocks.FROSTED_ICE);
    }

    static BlockPos find(ServerLevel level, Zone zone, int attempts, boolean safe) {
        if (attempts < 1 || attempts > 128) throw new IllegalArgumentException("Expected 1 to 128 attempts");
        var rng = ThreadLocalRandom.current();
        var parts = zone.getPieces();
        for (int i = 0; i < attempts; i++) {
            var box = parts.isEmpty() ? zone.getBounds() : parts.get(rng.nextInt(parts.size()));
            int x = (int) rng.nextLong(box.minX(), (long) box.maxX() + 1);
            int z = (int) rng.nextLong(box.minZ(), (long) box.maxZ() + 1);
            if (!safe) {
                int y = (int) rng.nextLong(box.minY(), (long) box.maxY() + 1);
                if (zone.contains(x,y,z)) return new BlockPos(x,y,z);
                continue;
            }
            int low = Math.max(box.minY(), level.getMinBuildHeight()+1);
            int high = Math.min(box.maxY(), level.getMaxBuildHeight()-2);
            if (high < low || !level.isInWorldBounds(new BlockPos(x,low,z))
                    || !level.getWorldBorder().isWithinBounds(x+0.2,z+0.2)
                    || !level.getWorldBorder().isWithinBounds(x+0.8,z+0.8)) continue;
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int height = high - low + 1;
            int start = rng.nextInt(height);
            // 每列最多检查六十四层。碰撞、危险方块和头顶净空均按普通站立玩家判断。
            for (int j = 0; j < Math.min(64,height); j++) {
                int y = low + (start+j) % height;
                if (!zone.contains(x,y,z)) continue;
                var pos = new BlockPos(x,y,z);
                var floor = pos.below();
                var ground = chunk.getBlockState(floor);
                if (ground.isAir() || unsafe(ground) || !ground.isFaceSturdy(chunk, floor, Direction.UP)) continue;
                var feet = chunk.getBlockState(pos);
                var head = chunk.getBlockState(pos.above());
                if (!feet.isAir() || !head.isAir() || unsafe(feet) || unsafe(head)) continue;
                if (level.noCollision(new AABB(x+0.2,y,z+0.2,x+0.8,y+1.8,z+0.8))) return pos;
            }
        }
        return null;
    }
}
