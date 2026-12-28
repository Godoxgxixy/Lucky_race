package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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

/** Строит трассу. Дорожки идут в сторону +Z, у всех одинаковые препятствия. */
final class Track {
	static final int Y = 220;
	static final int SECTIONS = 5;
	static final int SECTION = 20;
	static final int FIRST = 6;
	static final int FINISH = FIRST + SECTIONS * SECTION;
	static final int LANE_GAP = 9;
	static final int RADIUS = 16;
	static final int WALLS = SECTIONS * 3;
	static final String BOOST = "magenta_glazed_terracotta";
	private static final int[] WALL_AT = {2, 10, 18};
	static final int QUIET = 2 | 16;

	record Lucky(int lane, int wall, int dx) {}

	enum Theme {
		JUNGLE("moss_block", "mossy_cobblestone"),
		ICE("packed_ice", "snow_block"),
		NETHER("nether_bricks", "red_nether_bricks"),
		SLIME("lime_concrete", "green_concrete"),
		WATER("prismarine", "dark_prismarine"),
		CAVE("deepslate", "cobbled_deepslate"),
		CLOUDS("white_wool", "quartz_block"),
		CANDY("pink_concrete", "magenta_concrete");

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
	int forkSection = -1;

	Track(ServerLevel level, int x, int z, int lanes) {
		this.level = level;
		this.x = x;
		this.z = z;
		this.lanes = lanes;
		this.left = new int[lanes][WALLS];
	}

	static BlockState state(String name) {
		SelfTest.block(name);
		return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState();
	}

	int laneX(int lane) { return x + lane * LANE_GAP; }
	int wallZ(int wall) { return z + FIRST + (wall / 3) * SECTION + WALL_AT[wall % 3]; }
	int arenaX() { return x + (lanes - 1) * LANE_GAP / 2; }
	int arenaZ() { return z + FINISH + 8 + 10 + RADIUS; }

	/** Точка возврата после стены: внутри развилки она на той стороне, которую выбрал игрок. */
	double checkpointX(int lane, int wall, int side) {
		boolean insideFork = wall >= 0 && wall / 3 == forkSection && wall % 3 < 2;
		return laneX(lane) + 0.5 + (insideFork ? (side == 0 ? 2 : side) : 0);
	}

	int minX() { return x - 20; }
	int maxX() { return x + (lanes - 1) * LANE_GAP + 20; }
	int minZ() { return z - 2; }
	int maxZ() { return arenaZ() + RADIUS + 2; }
	int minY() { return Y - 4; }
	int maxY() { return Y + 16; }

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
		// Сначала жидкости, чтобы они исчезли раньше, чем их стенки.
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

	void set(int px, int py, int pz, String name) {
		level.setBlock(new BlockPos(px, py, pz), state(name), QUIET);
	}

	private void floor(int cx, int fz, int half, String name) {
		for (int dx = -half; dx <= half; dx++) set(cx + dx, Y, fz, name);
	}

	void build(Random random) {
		List<Theme> themes = new ArrayList<>(Arrays.asList(Theme.values()));
		Collections.shuffle(themes, random);
		forkSection = 1 + random.nextInt(3);
		for (int s = 0; s < SECTIONS; s++) {
			Theme theme = themes.get(s);
			if (s == forkSection) {
				for (int lane = 0; lane < lanes; lane++) fork(lane, s, theme);
				continue;
			}
			int layoutA = random.nextInt(3);
			int layoutB = (layoutA + 1 + random.nextInt(2)) % 3;
			int side = random.nextBoolean() ? 1 : -1;
			Block[] kinds = new Block[5];
			for (int i = 0; i < 5; i++) kinds[i] = kind(random.nextInt(100));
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
	}

	private static Block kind(int roll) {
		if (roll < 50) return LuckyRace.COMMON;
		if (roll < 68) return LuckyRace.RED;
		if (roll < 86) return LuckyRace.BLUE;
		return roll < 95 ? LuckyRace.BLACK : LuckyRace.RAINBOW;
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
		if (theme == Theme.CAVE) tunnel(cx, z0);
		for (int dz : new int[] {0, 1, 2, 10, 18, 19}) floor(cx, z0 + dz, 2, theme.floor);
		obstacle(cx, z0 + 3, theme, layoutA, side);
		obstacle(cx, z0 + 11, theme, layoutB, -side);
		int kind = 0;
		for (int i = 0; i < 3; i++) {
			int count = i == 0 ? 1 : 2;
			int wall = s * 3 + i;
			wall(cx, wallZ(wall), theme, 0, 99);
			for (int h = 1; h <= 2; h++) {
				if (h > count) set(cx, Y + h, wallZ(wall), "barrier");
				else putLucky(lane, wall, 0, h, kinds[kind++]);
			}
			left[lane][wall] = count;
		}
	}

	/** Развилка: слева прыжки и чёрные блоки, справа медленная, но спокойная дорога. */
	private void fork(int lane, int s, Theme theme) {
		int cx = laneX(lane);
		int z0 = z + FIRST + s * SECTION;
		for (int dz : new int[] {0, 1, 2, 18, 19}) floor(cx, z0 + dz, 3, theme.floor);
		for (int dz = 3; dz <= 17; dz++) {
			for (int dx = 1; dx <= 3; dx++) set(cx + dx, Y, z0 + dz, "soul_sand");
			for (int dy = 0; dy <= 4; dy++) set(cx, Y + dy, z0 + dz, "tinted_glass");
		}
		for (int dz : new int[] {3, 9, 10, 11, 17})
			for (int dx = -3; dx <= -1; dx++) set(cx + dx, Y, z0 + dz, theme.floor);
		set(cx - 2, Y, z0 + 6, "crying_obsidian");
		set(cx - 2, Y, z0 + 14, "crying_obsidian");
		for (int i = 0; i < 3; i++) {
			int wall = s * 3 + i;
			wall(cx, wallZ(wall), theme, -2, 2);
			for (int dx : new int[] {-2, 2}) {
				putLucky(lane, wall, dx, 1, dx < 0 ? LuckyRace.BLACK : LuckyRace.COMMON);
				set(cx + dx, Y + 2, wallZ(wall), "barrier");
			}
			left[lane][wall] = 1;
		}
	}

	private void wall(int cx, int wz, Theme theme, int openA, int openB) {
		for (int dx = -3; dx <= 3; dx++)
			for (int dy = 1; dy <= 10; dy++) {
				if ((dx == openA || dx == openB) && dy <= 2) continue;
				set(cx + dx, Y + dy, wz, dy <= 4 ? theme.wall : "barrier");
			}
	}

	private void putLucky(int lane, int wall, int dx, int height, Block kind) {
		BlockPos p = new BlockPos(laneX(lane) + dx, Y + height, wallZ(wall));
		level.setBlock(p, kind.defaultBlockState(), QUIET);
		lucky.put(p, new Lucky(lane, wall, dx));
	}

	private void tunnel(int cx, int z0) {
		for (int dz = 0; dz < SECTION; dz++) {
			for (int dy = 0; dy <= 5; dy++) {
				set(cx - 3, Y + dy, z0 + dz, "deepslate");
				set(cx + 3, Y + dy, z0 + dz, "deepslate");
			}
			for (int dx = -2; dx <= 2; dx++) set(cx + dx, Y + 5, z0 + dz, "deepslate");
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
			case SLIME -> {
				if (layout == 0) {
					for (int dx = 0; dx <= 1; dx++) {
						set(cx + dx * side, Y, oz + 2, "slime_block");
						set(cx - dx * side, Y, oz + 4, "slime_block");
					}
				} else if (layout == 1) {
					for (int dz = 1; dz <= 5; dz++) floor(cx, oz + dz, 1, dz % 2 == 0 ? "honey_block" : "slime_block");
				} else {
					for (int dx = -1; dx <= 1; dx++) set(cx + dx, Y - 1, oz + 3, "slime_block");
					set(cx + side, Y, oz + 1, "honey_block");
				}
			}
			case WATER -> pool(cx, oz, layout, side);
			case CAVE -> {
				for (int dz = 1; dz <= 5; dz++) floor(cx, oz + dz, 2, "deepslate");
				if (layout == 0) {
					// Змейка между перегородками
					for (int dy = 1; dy <= 4; dy++)
						for (int k = 0; k < 4; k++) {
							set(cx + side * (k - 2), Y + dy, oz + 2, "cobbled_deepslate");
							set(cx - side * (k - 2), Y + dy, oz + 4, "cobbled_deepslate");
						}
				} else if (layout == 1) {
					for (int dz = 2; dz <= 4; dz++) for (int dx = -2; dx <= 2; dx++) if (dx != side * (dz - 3)) set(cx + dx, Y, oz + dz, "air");
				} else {
					for (int dz : new int[] {2, 4}) for (int dx = -2; dx <= 2; dx++) if (dx != (dz == 2 ? side : -side)) set(cx + dx, Y + 1, oz + dz, "cobweb");
				}
			}
			case CLOUDS -> {
				if (layout == 0) {
					for (int dz = 1; dz <= 5; dz++) set(cx + side * (dz <= 2 ? -1 : dz == 3 ? 0 : 1), Y, oz + dz, "white_wool");
				} else if (layout == 1) {
					set(cx, Y, oz + 2, "white_wool");
					set(cx, Y, oz + 4, "white_wool");
				} else {
					for (int dz = 1; dz <= 5; dz++) if (dz != 3) set(cx, Y, oz + dz, "white_stained_glass");
				}
			}
			case CANDY -> {
				if (layout == 0) {
					floor(cx, oz, 1, BOOST);
				} else if (layout == 1) {
					for (int dz = 1; dz <= 5; dz++) floor(cx, oz + dz, 1, dz == 2 ? BOOST : "honeycomb_block");
				} else {
					floor(cx, oz, 1, BOOST);
					set(cx + side, Y, oz + 3, "slime_block");
				}
				if (layout == 0) floor(cx, oz + 5, 2, theme.floor);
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

	/** Бассейн глубиной 3 блока. Посередине стена: нужно нырнуть под неё. */
	private void pool(int cx, int oz, int layout, int side) {
		for (int dz = 0; dz <= 6; dz++)
			for (int dx = -3; dx <= 3; dx++) {
				set(cx + dx, Y - 3, oz + dz, "prismarine_bricks");
				if (Math.abs(dx) == 3) for (int dy = -2; dy <= 0; dy++) set(cx + dx, Y + dy, oz + dz, "light_blue_stained_glass");
				else if (dz == 0 || dz == 6) for (int dy = -2; dy <= -1; dy++) set(cx + dx, Y + dy, oz + dz, "prismarine_bricks");
			}
		int[] gates = layout == 0 ? new int[] {3} : layout == 1 ? new int[] {2, 4} : new int[] {3};
		for (int g : gates)
			for (int dx = -3; dx <= 3; dx++) {
				boolean hole = layout == 2 ? dx == side : layout == 0 || dx * (g == 2 ? side : -side) >= 0;
				for (int dy = -2; dy <= 4; dy++)
					if (!(hole && Math.abs(dx) < 3 && dy <= -1)) set(cx + dx, Y + dy, oz + g, "light_blue_stained_glass");
			}
		if (layout == 2) set(cx - side, Y - 2, oz + 2, "sea_lantern");
		for (int dy = -2; dy <= 0; dy++)
			for (int dz = 1; dz <= 5; dz++)
				for (int dx = -2; dx <= 2; dx++)
					if (level.getBlockState(new BlockPos(cx + dx, Y + dy, oz + dz)).isAir()) set(cx + dx, Y + dy, oz + dz, "water");
	}

	boolean cleared(int lane, int wall) {
		return left[lane][wall] <= 0;
	}

	/** Убирает блок удачи из учёта и открывает проход, когда стена пройдена. */
	Lucky breakLucky(BlockPos pos) {
		Lucky l = lucky.remove(pos);
		if (l == null) return null;
		left[l.lane()][l.wall()]--;
		if (cleared(l.lane(), l.wall())) set(laneX(l.lane()) + l.dx(), Y + 2, wallZ(l.wall()), "air");
		return l;
	}
}
