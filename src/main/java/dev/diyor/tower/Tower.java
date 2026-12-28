package dev.diyor.tower;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Место башен в небе: постройка и полная уборка. */
final class Tower {
	static final int BASE = 188;
	static final int HEIGHT = 12;
	static final int FLOORS = 10;
	static final int WALL = 11;
	static final int GAP = 34;
	static final int QUIET = 2 | 16;

	final ServerLevel level;
	final int x;
	final int z;
	final int towers;

	Tower(ServerLevel level, int x, int z, int towers) {
		this.level = level;
		this.x = x;
		this.z = z;
		this.towers = towers;
	}

	static BlockState state(String name) {
		return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState();
	}

	int centerX(int tower) {
		return x + tower * GAP;
	}

	private Iterable<BlockPos> box(int tower) {
		int cx = centerX(tower);
		return BlockPos.betweenClosed(cx - WALL, BASE, z - WALL, cx + WALL, BASE + FLOORS * HEIGHT, z + WALL);
	}

	boolean contains(BlockPos p) {
		return p.getY() >= BASE && p.getY() <= BASE + FLOORS * HEIGHT && Math.abs(p.getZ() - z) <= WALL
				&& p.getX() >= x - WALL && p.getX() <= centerX(towers - 1) + WALL;
	}

	boolean near(double px, double py, double pz) {
		return py > BASE - 25 && Math.abs(pz - z) < WALL + 30 && px > x - WALL - 30 && px < centerX(towers - 1) + WALL + 30;
	}

	boolean isFree() {
		for (int i = 0; i < towers; i++) for (BlockPos p : box(i)) if (!level.getBlockState(p).isAir()) return false;
		return true;
	}

	void clear() {
		BlockState air = state("air");
		for (int i = 0; i < towers; i++) {
			List<BlockPos> solid = new ArrayList<>();
			for (BlockPos p : box(i)) {
				BlockState s = level.getBlockState(p);
				if (s.isAir()) continue;
				if (s.getFluidState().isEmpty()) solid.add(p.immutable());
				else level.setBlock(p, air, QUIET);
			}
			for (BlockPos p : solid) level.setBlock(p, air, QUIET);
		}
	}
}
