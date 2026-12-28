package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Арены финальной битвы. Каждая со временем уменьшается по-своему. */
final class Arena {
	enum Kind {
		CLASSIC("Осыпающаяся крепость", "Края арены падают в пустоту"),
		VOLCANO("Вулкан", "Лава поднимается, беги на вершину!"),
		ICE("Тающий лёд", "Синее стекло сейчас исчезнет"),
		SHIP("Корабль в шторм", "Волны толкают, корабль разваливается"),
		ISLANDS("Парящие острова", "Сначала исчезнут мосты, потом острова");

		final String title;
		final String hint;

		Kind(String title, String hint) {
			this.title = title;
			this.hint = hint;
		}
	}

	private static final int START = 400;
	private static final int WARNING = 60;

	private final Game game;
	private final Track track;
	private final Random random;
	final Kind kind;
	private final int cx;
	private final int cz;
	private static final int Y = Track.Y;
	/** Части пола в том порядке, в котором они исчезают. Каждая клетка: {x, z}. */
	private final List<List<int[]>> stages = new ArrayList<>();
	private final List<Vec3> spawns = new ArrayList<>();
	private int interval = 160;
	private int lavaLevel;

	Arena(Game game, Track track, Kind kind, Random random) {
		this.game = game;
		this.track = track;
		this.kind = kind;
		this.random = random;
		this.cx = track.arenaX();
		this.cz = track.arenaZ();
	}

	Vec3 center() {
		return new Vec3(cx + 0.5, Y + 1 + (kind == Kind.VOLCANO ? 4 : 0), cz + 0.5);
	}

	Vec3 spawn(int index, int count) {
		return spawns.get(index * spawns.size() / Math.max(1, count) % spawns.size());
	}

	void build() {
		switch (kind) {
			case CLASSIC -> {
				for (int r = 0; r <= Track.RADIUS; r++) paint(ring(r), r % 4 == 3 ? "gilded_blackstone" : "polished_blackstone");
				for (int sx : new int[] {-6, 6}) for (int sz : new int[] {-6, 6}) column(cx + sx, cz + sz, 1, 3, "polished_blackstone_bricks");
				for (int r = Track.RADIUS; r > 5; r--) stages.add(ring(r));
				circleSpawns(10, 1);
			}
			case VOLCANO -> {
				for (int r = 0; r <= Track.RADIUS; r++) {
					int top = r <= 4 ? 4 : r <= 8 ? 3 : r <= 11 ? 2 : r <= 13 ? 1 : 0;
					if (r == Track.RADIUS) top = 6;
					for (int[] c : ring(r)) column(c[0], c[1], 0, top, r == Track.RADIUS ? "blackstone" : random.nextInt(9) == 0 ? "magma_block" : "smooth_basalt");
				}
				circleSpawns(10, 3);
			}
			case ICE -> {
				List<int[]> loose = new ArrayList<>();
				for (int r = 0; r <= Track.RADIUS; r++) {
					paint(ring(r), r <= 4 ? "packed_ice" : "blue_ice");
					if (r > 4) loose.addAll(ring(r));
				}
				for (int k = 0; k < 6; k++) {
					double a = Math.PI * k / 3;
					column(cx + (int) Math.round(Math.cos(a) * 7), cz + (int) Math.round(Math.sin(a) * 7), 1, 2, "snow_block");
				}
				Collections.shuffle(loose, random);
				interval = 20;
				for (int i = 0; i < loose.size(); i += 14) stages.add(new ArrayList<>(loose.subList(i, Math.min(loose.size(), i + 14))));
				circleSpawns(11, 1);
			}
			case SHIP -> {
				for (int dz = -15; dz <= 15; dz++) {
					int half = shipHalf(dz);
					for (int dx = -half; dx <= half; dx++) {
						boolean edge = Math.abs(dx) == half;
						track.set(cx + dx, Y, cz + dz, edge ? "dark_oak_planks" : "spruce_planks");
						if (Math.abs(dx) < half) track.set(cx + dx, Y - 1, cz + dz, "dark_oak_planks");
						if (edge && dz % 3 == 0) track.set(cx + dx, Y + 1, cz + dz, "dark_oak_fence");
					}
				}
				for (int mast : new int[] {-7, 7}) {
					column(cx, cz + mast, 1, 9, "stripped_dark_oak_log");
					for (int dx = -4; dx <= 4; dx++) for (int dy = 5; dy <= 8; dy++) if (dx != 0) track.set(cx + dx, Y + dy, cz + mast, "white_wool");
				}
				for (int k = 15; k > 4; k--) stages.add(shipRows(k));
				interval = 180;
				for (int dz : new int[] {-10, 10, -4, 4}) spawns.add(new Vec3(cx + (dz > 0 ? 2.5 : -1.5), Y + 1, cz + dz + 0.5));
			}
			case ISLANDS -> islands();
		}
	}

	private void islands() {
		for (int r = 0; r <= 5; r++) paint(ring(r), r < 5 ? "grass_block" : "stone");
		track.set(cx, Y, cz, "sea_lantern");
		List<int[]> bridges = new ArrayList<>();
		List<List<int[]>> islands = new ArrayList<>();
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
			int ix = cx + d[0] * 13;
			int iz = cz + d[1] * 13;
			List<int[]> cells = new ArrayList<>();
			for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (dx * dx + dz * dz <= 10) cells.add(new int[] {ix + dx, iz + dz});
			paint(cells, "grass_block");
			for (int[] c : cells) if (random.nextBoolean()) track.set(c[0], Y - 1, c[1], "dirt");
			track.set(ix + d[1] * 2, Y + 1, iz + d[0] * 2, "hay_block");
			track.set(ix - d[0] * 3, Y, iz - d[1] * 3, "slime_block");
			for (int k = 6; k <= 9; k++) bridges.add(new int[] {cx + d[0] * k, cz + d[1] * k});
			islands.add(cells);
			spawns.add(new Vec3(ix + 0.5, Y + 1, iz + 0.5));
		}
		paint(bridges, "oak_planks");
		stages.add(bridges);
		Collections.shuffle(islands, random);
		stages.addAll(islands);
		interval = 300;
	}

	private int shipHalf(int dz) {
		int a = Math.abs(dz);
		return a <= 9 ? 6 : 6 - (a - 9) * 5 / 6;
	}

	private List<int[]> shipRows(int k) {
		List<int[]> cells = new ArrayList<>();
		for (int dz : new int[] {-k, k}) for (int dx = -6; dx <= 6; dx++) if (Math.abs(dx) <= shipHalf(dz)) cells.add(new int[] {cx + dx, cz + dz});
		return cells;
	}

	private List<int[]> ring(int r) {
		List<int[]> cells = new ArrayList<>();
		for (int dx = -r - 1; dx <= r + 1; dx++)
			for (int dz = -r - 1; dz <= r + 1; dz++)
				if ((int) Math.sqrt(dx * dx + dz * dz) == r) cells.add(new int[] {cx + dx, cz + dz});
		return cells;
	}

	private void circleSpawns(int radius, int height) {
		for (int k = 0; k < 12; k++) {
			double a = Math.PI * 2 * k / 12;
			spawns.add(new Vec3(cx + 0.5 + Math.cos(a) * radius, Y + height, cz + 0.5 + Math.sin(a) * radius));
		}
	}

	private void column(int x, int z, int from, int to, String name) {
		for (int dy = from; dy <= to; dy++) track.set(x, Y + dy, z, name);
	}

	private void paint(List<int[]> cells, String name) {
		for (int[] c : cells) track.set(c[0], Y, c[1], name);
	}

	/** Вызывается каждый тик битвы. */
	void tick(int t) {
		if (kind == Kind.VOLCANO) volcano(t);
		if (kind == Kind.SHIP) storm(t);
		if (t < START) return;
		int stage = (t - START) / interval;
		if ((t - START) % interval == 0 && stage < stages.size()) {
			List<int[]> cells = stages.get(stage);
			for (int[] c : cells) {
				BlockPos p = new BlockPos(c[0], Y, c[1]);
				if (!track.level.getBlockState(p).isAir()) track.set(c[0], Y, c[1], kind == Kind.ICE ? "light_blue_stained_glass" : "red_concrete");
			}
			game.later(WARNING, () -> drop(cells));
		}
	}

	private void drop(List<int[]> cells) {
		for (int[] c : cells) for (int dy = -1; dy <= 9; dy++) track.set(c[0], Y + dy, c[1], "air");
	}

	private void volcano(int t) {
		if (t < START || lavaLevel >= 3 || (t - START) % 220 != 0) return;
		int height = ++lavaLevel;
		for (Racer r : game.racers()) {
			game.cmd.title(r.name, "red", "Лава поднимается!", "Выше, выше!");
			game.cmd.sound(r.name, "block.lava.pop", 0.6);
		}
		game.later(WARNING, () -> fillLava(height));
	}

	private void fillLava(int h) {
		for (int r = 0; r < Track.RADIUS; r++)
			for (int[] c : ring(r)) {
				BlockState s = track.level.getBlockState(new BlockPos(c[0], Y + h, c[1]));
				if (s.isAir()) track.set(c[0], Y + h, c[1], "lava");
			}
	}

	private void storm(int t) {
		if (t % 160 == 100) {
			for (Racer r : game.racers()) game.cmd.bar(r.name, "Идёт волна!");
			boolean left = random.nextBoolean();
			game.later(30, () -> game.wave(new Vec3(left ? -0.75 : 0.75, 0.35, 0)));
		}
		if (t % 90 == 45) game.powers.strike(new Vec3(cx + random.nextInt(9) - 3.5, Y + 1, cz + random.nextInt(19) - 8.5), null, 3);
	}

	/** Все клетки пола, на которых можно стоять: нужно для проверок. */
	Set<BlockPos> spawnFloors() {
		Set<BlockPos> set = new LinkedHashSet<>();
		for (Vec3 v : spawns) set.add(BlockPos.containing(v.x, v.y - 1, v.z));
		return set;
	}
}
