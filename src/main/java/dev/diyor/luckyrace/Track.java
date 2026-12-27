package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Строит трассу и арену. Дорожки идут в сторону +Z, у всех одинаковые препятствия. */
final class Track {
	static final int Y = 220;
	static final int SECTIONS = 5;
	static final int SECTION = 20;
	static final int FIRST = 6;
	static final int FINISH = FIRST + SECTIONS * SECTION;
	static final int LANE_GAP = 9;
	static final int RADIUS = 16;
	static final int WALLS = SECTIONS * 3;
	private static final int[] WALL_AT = {2, 10, 18};
	private static final int QUIET = 2 | 16;

	record Lucky(int lane, int wall) {}

	private enum Theme {
		JUNGLE("moss_block", "mossy_cobblestone"),
		ICE("packed_ice", "snow_block"),
		NETHER("nether_bricks", "red_nether_bricks");

		final String floor;
		final String wall;

		Theme(String floor, String wall) {
			this.floor = floor;
			this.wall = wall;
		}
	}

	final ServerLevel level;
	final int x;
	final int z;
	final int lanes;
	final Map<BlockPos, Lucky> lucky = new HashMap<>();
	final int[][] left;

	Track(ServerLevel level, int x, int z, int lanes) {
		this.level = level;
		this.x = x;
		this.z = z;
		this.lanes = lanes;
		this.left = new int[lanes][WALLS];
	}

	static BlockState state(String name) {
		return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState();
	}

	int laneX(int lane) { return x + lane * LANE_GAP; }
	int wallZ(int wall) { return z + FIRST + (wall / 3) * SECTION + WALL_AT[wall % 3]; }
	int arenaX() { return x + (lanes - 1) * LANE_GAP / 2; }
	int arenaZ() { return z + FINISH + 8 + 10 + RADIUS; }

	int minX() { return x - 20; }
	int maxX() { return x + (lanes - 1) * LANE_GAP + 20; }
	int minZ() { return z - 2; }
	int maxZ() { return arenaZ() + RADIUS + 2; }
	int minY() { return Y - 2; }
	int maxY() { return Y + 14; }

	boolean contains(BlockPos p) {
		return p.getX() >= minX() && p.getX() <= maxX() && p.getY() >= minY() && p.getY() <= maxY()
				&& p.getZ() >= minZ() && p.getZ() <= maxZ();
	}

	/** Игра не начнётся, если в этом месте неба уже что-то построено. */
	boolean isFree() {
		for (BlockPos p : box()) if (!level.getBlockState(p).isAir()) return false;
		return true;
	}

	void clear() {
		BlockState air = state("air");
		// Сверху вниз, чтобы лава исчезла раньше, чем её стенки.
		List<BlockPos> solid = new ArrayList<>();
		for (BlockPos p : box()) {
			BlockState s = level.getBlockState(p);
			if (s.isAir()) continue;
			if (s.getFluidState().isEmpty()) solid.add(p.immutable());
			else level.setBlock(p, air, QUIET);
		}
		for (BlockPos p : solid) level.setBlock(p, air, QUIET);
	}

	private Iterable<BlockPos> box() {
		return BlockPos.betweenClosed(minX(), minY(), minZ(), maxX(), maxY(), maxZ());
	}

	private void set(int px, int py, int pz, BlockState s) {
		level.setBlock(new BlockPos(px, py, pz), s, QUIET);
	}

	private void set(int px, int py, int pz, String name) {
		set(px, py, pz, state(name));
	}

	private void floor(int cx, int fz, int half, String name) {
		for (int dx = -half; dx <= half; dx++) set(cx + dx, Y, fz, name);
	}

	void build(Random random) {
		int previous = -1;
		for (int s = 0; s < SECTIONS; s++) {
			int t = random.nextInt(3);
			if (t == previous) t = (t + 1 + random.nextInt(2)) % 3;
			previous = t;
			Theme theme = Theme.values()[t];
			int layoutA = random.nextInt(3);
			int layoutB = (layoutA + 1 + random.nextInt(2)) % 3;
			int side = random.nextBoolean() ? 1 : -1;
			Block[] kinds = new Block[5];
			for (int i = 0; i < 5; i++) {
				int roll = random.nextInt(10);
				kinds[i] = roll < 6 ? LuckyRace.COMMON : roll < 8 ? LuckyRace.RED : LuckyRace.BLUE;
			}
			for (int lane = 0; lane < lanes; lane++) section(lane, s, theme, layoutA, layoutB, side, kinds);
		}
		for (int lane = 0; lane < lanes; lane++) {
			int cx = laneX(lane);
			for (int dz = 0; dz < FIRST; dz++) floor(cx, z + dz, 2, "smooth_quartz");
			for (int dz = 0; dz < 8; dz++)
				for (int dx = -2; dx <= 2; dx++)
					set(cx + dx, Y, z + FINISH + dz, (dx + dz & 1) == 0 ? "black_concrete" : "white_concrete");
		}
		gate(true);
		arena();
	}

	/** Стеклянные ворота на старте. */
	void gate(boolean closed) {
		for (int lane = 0; lane < lanes; lane++)
			for (int dx = -2; dx <= 2; dx++)
				for (int dy = 1; dy <= 3; dy++)
					set(laneX(lane) + dx, Y + dy, z + FIRST - 1, closed ? "glass" : "air");
	}

	private void section(int lane, int s, Theme theme, int layoutA, int layoutB, int side, Block[] kinds) {
		int cx = laneX(lane);
		int z0 = z + FIRST + s * SECTION;
		for (int dz : new int[] {0, 1, 2, 10, 18, 19}) floor(cx, z0 + dz, 2, theme.floor);
		obstacle(cx, z0 + 3, theme, layoutA, side);
		obstacle(cx, z0 + 11, theme, layoutB, -side);

		int kind = 0;
		for (int i = 0; i < 3; i++) {
			int wall = s * 3 + i;
			int wz = wallZ(wall);
			for (int dx = -3; dx <= 3; dx++) {
				for (int dy = 1; dy <= 10; dy++) {
					if (dx == 0 && dy <= 2) continue;
					set(cx + dx, Y + dy, wz, dy <= 4 ? theme.wall : "barrier");
				}
			}
			int count = i == 0 ? 1 : 2;
			for (int h = 1; h <= 2; h++) {
				if (h > count) {
					set(cx, Y + h, wz, "barrier");
					continue;
				}
				BlockPos p = new BlockPos(cx, Y + h, wz);
				level.setBlock(p, kinds[kind++].defaultBlockState(), QUIET);
				lucky.put(p, new Lucky(lane, wall));
			}
			left[lane][wall] = count;
		}
	}

	/** Препятствие длиной 7 блоков. Первый и последний ряд всегда целые. */
	private void obstacle(int cx, int oz, Theme theme, int layout, int side) {
		floor(cx, oz, 2, theme.floor);
		floor(cx, oz + 6, 2, theme.floor);
		switch (theme) {
			case JUNGLE -> {
				if (layout == 0) {
					set(cx + side, Y, oz + 3, "jungle_log");
				} else if (layout == 1) {
					for (int dz = 1; dz <= 5; dz++) set(cx + side * (dz < 3 ? 1 : dz == 3 ? 0 : -1), Y, oz + dz, "jungle_log");
				} else {
					set(cx - side, Y, oz + 2, "jungle_log");
					set(cx, Y + 1, oz + 4, "jungle_log");
				}
			}
			case ICE -> {
				if (layout == 0) {
					for (int dz = 1; dz <= 5; dz++) floor(cx, oz + dz, 0, "blue_ice");
				} else if (layout == 1) {
					for (int dz : new int[] {1, 2, 4, 5}) floor(cx + (dz < 3 ? side : -side), oz + dz, 0, "blue_ice");
				} else {
					for (int dz = 1; dz <= 5; dz++) floor(cx, oz + dz, 1, dz == 3 ? "slime_block" : "blue_ice");
					for (int dx = -1; dx <= 1; dx++) set(cx + dx, Y + 1, oz + 4, "snow_block");
				}
			}
			case NETHER -> {
				if (layout == 0) {
					lava(cx, oz);
					set(cx, Y, oz + 2, "nether_bricks");
					set(cx + side, Y, oz + 4, "nether_bricks");
				} else if (layout == 1) {
					for (int dz = 1; dz <= 5; dz++)
						for (int dx = -1; dx <= 1; dx++)
							set(cx + dx, Y, oz + dz, (dx + dz & 1) == 0 ? "magma_block" : "soul_sand");
				} else {
					lava(cx, oz);
					for (int dz = 1; dz <= 5; dz++) set(cx + side * (dz <= 3 ? 1 : 0), Y, oz + dz, "nether_bricks");
				}
			}
		}
	}

	private void lava(int cx, int oz) {
		for (int dz = 1; dz <= 5; dz++) {
			for (int dx = -2; dx <= 2; dx++) set(cx + dx, Y - 1, oz + dz, "nether_bricks");
			set(cx - 2, Y, oz + dz, "magma_block");
			set(cx + 2, Y, oz + dz, "magma_block");
		}
		for (int dz = 1; dz <= 5; dz++)
			for (int dx = -1; dx <= 1; dx++) set(cx + dx, Y, oz + dz, "lava");
	}

	private void arena() {
		for (int r = 0; r <= RADIUS; r++) ring(r, r % 4 == 3 ? "gilded_blackstone" : "polished_blackstone");
		for (int sx : new int[] {-6, 6})
			for (int sz : new int[] {-6, 6})
				for (int dy = 1; dy <= 3; dy++) set(arenaX() + sx, Y + dy, arenaZ() + sz, "polished_blackstone_bricks");
	}

	/** Кольцо пола арены. Если блок "air", убирает и всё, что стоит на нём. */
	void ring(int r, String name) {
		BlockState s = state(name);
		for (int dx = -r - 1; dx <= r + 1; dx++) {
			for (int dz = -r - 1; dz <= r + 1; dz++) {
				if ((int) Math.sqrt(dx * dx + dz * dz) != r) continue;
				set(arenaX() + dx, Y, arenaZ() + dz, s);
				if (s.isAir()) for (int dy = 1; dy <= 3; dy++) set(arenaX() + dx, Y + dy, arenaZ() + dz, s);
			}
		}
	}

	/** Возвращает true, если стена на дорожке теперь полностью пройдена. */
	boolean breakLucky(BlockPos pos) {
		Lucky l = lucky.remove(pos);
		if (l == null || --left[l.lane()][l.wall()] > 0) return false;
		set(laneX(l.lane()), Y + 2, wallZ(l.wall()), "air");
		return true;
	}
}
