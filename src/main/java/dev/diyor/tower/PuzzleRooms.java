package dev.diyor.tower;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Комнаты-задачи. */
final class PuzzleRooms {
	private PuzzleRooms() {}

	private static void lava(Run run) {
		run.fill(-10, 1, -10, 10, 1, 10, "lava");
	}

	private static boolean onGround(Run run, Hero h) {
		return run.game.player(h).onGround();
	}

	/** Прыжки над лавой. Дойти должны все, кто на ногах. */
	static final class Parkour extends Room {
		final List<int[]> path = new ArrayList<>();
		private final Map<BlockPos, Integer> crumbling = new HashMap<>();
		private final Map<BlockPos, Integer> returning = new HashMap<>();
		private final Set<BlockPos> weak = new HashSet<>();
		private final Map<Hero, Integer> checkpoint = new HashMap<>();
		private final List<int[]> pads = new ArrayList<>();
		private final Set<Hero> arrived = new HashSet<>();

		Parkour(Run run, Random random) { super(run, random); }

		@Override String title() { return "Лавовый паркур"; }
		@Override String goal() { return "Доберись до изумрудной площадки: " + arrived.size() + "/" + run.playing().size(); }
		@Override Vec3 entry() { return run.at(-9, 5, -9); }

		@Override void build() {
			lava(run);
			pad(-9, 4, -9, "smooth_quartz");
			int[] rows = {-9, -3, 3, 9};
			int y = 4;
			for (int row = 0; row < rows.length; row++) {
				int dir = row % 2 == 0 ? 1 : -1;
				int z = rows[row];
				// От площадки до площадки: опоры через два блока.
				for (int step : new int[] {-5, -2, 1, 3, 5}) {
					int px = step * dir;
					y = Math.max(3, Math.min(6, y + random.nextInt(3) - 1));
					stone(px, y, clamp(z + random.nextInt(3) - 1), random.nextInt(6 - 2 * run.game.difficulty.level) == 0);
				}
				y = Math.max(3, Math.min(6, y));
				boolean last = row == rows.length - 1;
				pad(9 * dir, y, z, last ? "emerald_block" : "smooth_quartz");
				if (last) break;
				pads.add(new int[] {9 * dir, y, z});
				stone(9 * dir, y, z + 3, false);
				pad(9 * dir, y, rows[row + 1], "smooth_quartz");
			}
		}

		private static int clamp(int z) { return Math.max(-9, Math.min(9, z)); }

		private void pad(int x, int y, int z, String block) {
			for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) run.set(x + dx, y, z + dz, block);
			path.add(new int[] {x, y, z, 1});
		}

		private void stone(int x, int y, int z, boolean crumbles) {
			run.set(x, y, z, crumbles ? "sandstone" : run.style()[2].equals("magma_block") ? "gold_block" : run.style()[2]);
			if (crumbles) weak.add(run.pos(x, y, z));
			// На изи и обычной опоры шире, чтобы было куда приземлиться.
			if (run.game.difficulty.level == 0) for (int dz : new int[] {-1, 1}) if (Math.abs(z + dz) <= 10) {
				run.set(x, y, z + dz, crumbles ? "sandstone" : run.style()[2].equals("magma_block") ? "gold_block" : run.style()[2]);
				if (crumbles) weak.add(run.pos(x, y, z + dz));
			}
			path.add(new int[] {x, y, z, 0});
		}

		@Override void tick() {
			for (Hero h : run.playing()) {
				Vec3 at = run.local(run.game.player(h));
				if (at.y < 2.1) {
					int c = checkpoint.getOrDefault(h, -1);
					run.fell(h, 3);
					if (c >= 0 && h.playing()) {
						int[] p = pads.get(c);
						Vec3 v = run.at(p[0], p[1] + 1, p[2]);
						run.game.cmd.tp(h.name, v.x, v.y, v.z, 0, 0);
					}
					continue;
				}
				if (!onGround(run, h)) continue;
				for (int i = 0; i < pads.size(); i++) {
					int[] p = pads.get(i);
					if (Math.abs(at.x - p[0]) < 1.6 && Math.abs(at.z - p[2]) < 1.6 && at.y > p[1] && i > checkpoint.getOrDefault(h, -1)) {
						checkpoint.put(h, i);
						run.game.cmd.sound(h.name, "block.note_block.pling", 1.2);
					}
				}
				int[] end = path.get(path.size() - 1);
				if (Math.abs(at.x - end[0]) < 1.6 && Math.abs(at.z - end[2]) < 1.6 && at.y > end[1] && arrived.add(h))
					run.game.cmd.sound(h.name, "entity.player.levelup", 1);
				BlockPos under = run.game.player(h).blockPosition().below();
				if (weak.contains(under) && !crumbling.containsKey(under) && !returning.containsKey(under)) crumbling.put(under, t + 26 - 5 * run.game.difficulty.level);
			}
			for (BlockPos p : List.copyOf(crumbling.keySet())) if (t >= crumbling.get(p)) {
				crumbling.remove(p);
				returning.put(p, t + 50);
				run.tower.level.setBlock(p, Tower.state("air"), Tower.QUIET);
			}
			for (BlockPos p : List.copyOf(returning.keySet())) if (t >= returning.get(p)) {
				returning.remove(p);
				run.tower.level.setBlock(p, Tower.state("sandstone"), Tower.QUIET);
			}
			if (!run.playing().isEmpty() && arrived.containsAll(run.playing())) done = true;
		}

		private final Map<Hero, Integer> botStep = new HashMap<>();

		@Override void demo(Hero h) {
			int i = Math.min(path.size() - 1, botStep.merge(h, 1, Integer::sum));
			int[] p = path.get(i);
			run.game.botMove(h, run.at(p[0], p[1] + 1, p[2]));
		}
	}

	/** Тёмный лабиринт с охотником. */
	static final class Maze extends Room {
		private final List<BlockPos> keys = new ArrayList<>();

		Maze(Run run, Random random) { super(run, random); }

		@Override String title() { return "Лабиринт"; }
		@Override String goal() { return "Найди светящиеся кристаллы и нажми на них: осталось " + keys.size(); }
		@Override Vec3 entry() { return run.at(-10, 1, -10); }

		@Override void build() {
			int n = 11;
			run.fill(-10, 1, -10, 10, 3, 10, run.style()[1].equals("purpur_pillar") ? "purpur_block" : run.style()[1]);
			boolean[][] seen = new boolean[n][n];
			int[][] dist = new int[n][n];
			int[][] exits = new int[n][n];
			ArrayDeque<int[]> stack = new ArrayDeque<>();
			stack.push(new int[] {0, 0});
			seen[0][0] = true;
			open(0, 0);
			int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
			while (!stack.isEmpty()) {
				int[] c = stack.peek();
				List<int[]> next = new ArrayList<>();
				for (int[] d : dirs) {
					int a = c[0] + d[0], b = c[1] + d[1];
					if (a >= 0 && b >= 0 && a < n && b < n && !seen[a][b]) next.add(d);
				}
				if (next.isEmpty()) {
					stack.pop();
					continue;
				}
				int[] d = next.get(random.nextInt(next.size()));
				int a = c[0] + d[0], b = c[1] + d[1];
				seen[a][b] = true;
				dist[a][b] = dist[c[0]][c[1]] + 1;
				exits[a][b]++;
				exits[c[0]][c[1]]++;
				open(c[0] * 2 + d[0], c[1] * 2 + d[1]);
				open(a * 2, b * 2);
				stack.push(new int[] {a, b});
			}
			// Ключи лежат в самых далёких тупиках, чтобы не перекрывать дорогу.
			List<int[]> ends = new ArrayList<>();
			for (int a = 0; a < n; a++) for (int b = 0; b < n; b++) if (exits[a][b] == 1 && a + b > 0) ends.add(new int[] {a, b});
			ends.sort((p, q) -> dist[q[0]][q[1]] - dist[p[0]][p[1]]);
			int count = Math.min(ends.size(), 3 + run.game.difficulty.level);
			for (int i = 0; i < count; i++) {
				int[] e = ends.get(i * Math.max(1, (ends.size() - 1) / count) % ends.size());
				int px = e[0] * 2 - 10, pz = e[1] * 2 - 10;
				BlockPos p = run.pos(px, 1, pz);
				if (keys.contains(p)) continue;
				run.set(px, 1, pz, "verdant_froglight");
				keys.add(p);
			}
		}

		private void open(int gx, int gz) {
			run.fill(gx - 10, 1, gz - 10, gx - 10, 3, gz - 10, "air");
		}

		@Override void use(Hero h, BlockPos pos) {
			if (!keys.remove(pos)) return;
			run.tower.level.setBlock(pos, Tower.state("air"), Tower.QUIET);
			for (Hero each : run.playing()) run.game.cmd.sound(each.name, "block.amethyst_block.resonate", 1.3);
		}

		@Override void tick() {
			if (t % 100 == 1) for (Hero h : run.playing()) run.game.cmd.effect(h.name, "darkness", 8, 0);
			if (t == 240 || t % 1200 == 1199) {
				run.mob("husk", run.at(10, 1, 10), 40, 5, 0.2, "CustomName:\"Охотник\"");
				for (Hero h : run.playing()) {
					run.game.cmd.bar(h.name, "Кто-то вошёл в лабиринт...");
					run.game.cmd.sound(h.name, "entity.warden.nearby_close", 0.8);
				}
			}
			if (keys.isEmpty()) done = true;
		}

		@Override void demo(Hero h) {
			if (!keys.isEmpty()) run.game.useBlock(run.game.player(h), keys.get(0));
		}
	}

	/** Лазеры у пола: их перепрыгивают, пока выключают четыре пульта. */
	static final class Lasers extends Room {
		private final List<Entity> bars = new ArrayList<>();
		private final List<BlockPos> consoles = new ArrayList<>();
		private Entity arm;
		private double angle;
		private double turn;

		Lasers(Run run, Random random) { super(run, random); }

		@Override String title() { return "Лазеры"; }
		@Override String goal() { return "Прыгай через лучи и нажми пульты: осталось " + consoles.size(); }

		@Override void build() {
			for (int[] c : new int[][] {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}}) {
				run.fill(c[0], 1, c[1], c[0], 1, c[1], run.style()[2]);
				run.set(c[0], 2, c[1], "redstone_block");
				consoles.add(run.pos(c[0], 2, c[1]));
			}
			run.set(0, 1, 0, "redstone_block");
			for (int i = 0; i < 2; i++) bars.add(run.box(run.at(0, 1.35, 0), "redstone_block", -10.5, -0.06, -0.06, 21, 0.12, 0.12));
			arm = run.box(run.at(0, 1.35, 0), "gold_block", -9.8, -0.06, -0.06, 19.6, 0.12, 0.12);
			turn = (random.nextBoolean() ? 1 : -1) * (0.8 + 0.35 * run.game.difficulty.level);
		}

		private double barZ(int i) {
			return Math.sin(t * (0.018 + 0.008 * i + 0.006 * run.game.difficulty.level) + i * 2.4) * 9.5;
		}

		@Override void use(Hero h, BlockPos pos) {
			BlockPos hit = consoles.contains(pos) ? pos : consoles.contains(pos.above()) ? pos.above() : null;
			if (hit == null) return;
			consoles.remove(hit);
			run.tower.level.setBlock(hit, Tower.state("emerald_block"), Tower.QUIET);
			run.game.soundAt(Vec3.atCenterOf(hit), "block.beacon.deactivate", 1.5);
		}

		@Override void tick() {
			for (int i = 0; i < bars.size(); i++) if (bars.get(i) != null) {
				Vec3 v = run.at(0, 1.35, barZ(i));
				bars.get(i).setPos(v.x, v.y, v.z);
			}
			angle = (angle + turn) % 360;
			if (arm != null) arm.setYRot((float) angle);
			double rad = Math.toRadians(angle);
			for (Hero h : run.playing()) {
				Vec3 at = run.local(run.game.player(h));
				if (at.y > 1.45 || h.safeUntil > run.game.now()) continue;
				boolean hit = false;
				for (int i = 0; i < bars.size(); i++) if (Math.abs(at.z - barZ(i)) < 0.36) hit = true;
				// Расстояние до вращающегося луча: он проходит через центр под углом angle.
				if (Math.abs(at.x * Math.sin(rad) - at.z * Math.cos(rad)) < 0.36 && at.x * at.x + at.z * at.z < 96) hit = true;
				if (hit) {
					run.game.hurt(h, 4);
					h.safeUntil = Math.max(h.safeUntil, run.game.now() + 16);
					run.game.cmd.sound(h.name, "block.fire.extinguish", 1.6);
				}
			}
			if (consoles.isEmpty()) done = true;
		}

		@Override void demo(Hero h) {
			if (!consoles.isEmpty()) run.game.useBlock(run.game.player(h), consoles.get(0));
		}
	}

	/** Блоки исчезают под ногами. */
	static final class Falling extends Room {
		private static final int TIME = 20 * 30;
		private final Map<BlockPos, Integer> stepped = new HashMap<>();
		private final Map<BlockPos, Integer> gone = new HashMap<>();

		Falling(Run run, Random random) { super(run, random); }

		@Override String title() { return "Исчезающий пол"; }
		@Override String goal() { return "Не стой на месте! Осталось " + Math.max(0, (TIME - t) / 20) + " с"; }
		@Override Vec3 entry() { return run.at(0, 8, 0); }

		@Override void build() {
			lava(run);
			for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) {
				if (x * x + z * z <= 52) run.set(x, 7, z, "snow_block");
				if (x * x + z * z <= 36) run.set(x, 4, z, "packed_ice");
			}
		}

		@Override void tick() {
			int delay = 20 - 3 * run.game.difficulty.level;
			for (Hero h : run.playing()) {
				if (run.local(run.game.player(h)).y < 2.1) {
					run.fell(h, 3);
					continue;
				}
				if (t < 40 || !onGround(run, h)) continue;
				Vec3 p = run.game.player(h).position();
				// Человек может стоять на краю, поэтому проверяем все блоки под ступнями.
				for (double dx : new double[] {-0.3, 0.3}) for (double dz : new double[] {-0.3, 0.3}) {
					BlockPos under = BlockPos.containing(p.x + dx, p.y - 0.5, p.z + dz);
					if (!run.tower.level.getBlockState(under).isAir()) stepped.putIfAbsent(under, t + delay);
				}
			}
			for (BlockPos p : List.copyOf(stepped.keySet())) if (t >= stepped.get(p)) {
				stepped.remove(p);
				gone.put(p, t + 170);
				run.tower.level.setBlock(p, Tower.state("air"), Tower.QUIET);
			}
			for (BlockPos p : List.copyOf(gone.keySet())) if (t >= gone.get(p)) {
				gone.remove(p);
				run.tower.level.setBlock(p, Tower.state(p.getY() == run.fy() + 7 ? "snow_block" : "packed_ice"), Tower.QUIET);
			}
			if (t >= TIME) done = true;
		}

		@Override void demo(Hero h) {
			run.game.botMove(h, run.at(random.nextInt(9) - 4, 8, random.nextInt(9) - 4));
		}
	}

	/** Запомнить порядок плит. В кооперативе порядок видит только один игрок. */
	static final class Sequence extends Room {
		private static final int SHOW = 22;
		private static final String[] COLORS = {"red_concrete", "orange_concrete", "yellow_concrete", "lime_concrete", "light_blue_concrete", "purple_concrete"};
		private static final String[] NAMES = {"красная", "оранжевая", "жёлтая", "зелёная", "голубая", "фиолетовая"};
		private final int[][] pads = {{-6, -2}, {0, -2}, {6, -2}, {-6, 5}, {0, 5}, {6, 5}};
		private final List<Integer> order = new ArrayList<>();
		private final Map<Hero, Integer> standing = new HashMap<>();
		private int round;
		private int step;
		private int showAt = 40;
		private Hero seer;

		Sequence(Run run, Random random) { super(run, random); }

		@Override String title() { return "Память"; }
		@Override String goal() { return "Раунд " + Math.min(3, round + 1) + "/3, шаг " + step + "/" + order.size() + (seer == null ? "" : ". Порядок видит " + seer.name); }

		@Override void build() {
			for (int i = 0; i < pads.length; i++) paint(i, COLORS[i]);
			next();
		}

		private void paint(int i, String block) {
			for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) run.set(pads[i][0] + dx, 0, pads[i][1] + dz, block);
		}

		private void next() {
			order.clear();
			int length = 3 + round + run.game.difficulty.level;
			for (int i = 0; i < length; i++) {
				int n = random.nextInt(pads.length);
				if (i > 0 && n == order.get(i - 1)) n = (n + 1 + random.nextInt(pads.length - 1)) % pads.length;
				order.add(n);
			}
			step = 0;
			showAt = t + 40;
			List<Hero> list = run.playing();
			seer = list.size() > 1 ? list.get(round % list.size()) : null;
		}

		private boolean showing() { return t < showAt + order.size() * SHOW; }

		@Override void tick() {
			if (t >= showAt && showing()) {
				int k = (t - showAt) / SHOW, phase = (t - showAt) % SHOW;
				int pad = order.get(k);
				if (phase == 0) {
					if (seer == null) paint(pad, "sea_lantern");
					for (Hero h : run.playing()) {
						if (seer == null || h == seer) {
							run.game.cmd.title(h.name, "white", NAMES[pad], (k + 1) + " из " + order.size());
							run.game.cmd.sound(h.name, "block.note_block.bell", 0.6 + pad * 0.2);
						} else {
							run.game.cmd.bar(h.name, "Слушай " + seer.name + ": порядок видит только он");
						}
					}
				}
				if (phase == SHOW - 5) paint(pad, COLORS[pad]);
			}
			if (showing()) return;
			if (seer != null && !run.heroes.contains(seer)) next();
			for (Hero h : run.playing()) {
				Vec3 at = run.local(run.game.player(h));
				int on = -1;
				if (at.y < 1.2) for (int i = 0; i < pads.length; i++) if (Math.abs(at.x - pads[i][0]) < 1.4 && Math.abs(at.z - pads[i][1]) < 1.4) on = i;
				int before = standing.getOrDefault(h, -1);
				standing.put(h, on);
				if (on < 0 || on == before || h == seer && run.playing().size() > 1) continue;
				if (order.get(step) == on) {
					run.game.cmd.sound(h.name, "block.note_block.pling", 0.7 + step * 0.12);
					if (++step == order.size()) {
						if (++round == 3) done = true;
						else next();
						return;
					}
				} else {
					for (Hero each : run.playing()) {
						run.game.cmd.title(each.name, "red", "Неверно!", "Порядок покажут ещё раз");
						run.game.hurt(each, 3);
					}
					step = 0;
					showAt = t + 40;
					return;
				}
			}
		}

		@Override void demo(Hero h) {
			if (showing() || h == seer && run.playing().size() > 1) return;
			for (Hero other : run.playing()) if (other != seer || run.playing().size() == 1) {
				if (other != h) return;
				break;
			}
			int pad = order.get(step);
			// Сначала сойти с плиты, потом встать на нужную.
			if (standing.getOrDefault(h, -1) >= 0) run.game.botMove(h, run.at(0, 1, -8));
			else run.game.botMove(h, run.at(pads[pad][0], 1, pads[pad][1]));
		}
	}

	/** Лампы: каждая переключает себя и соседей. */
	static final class Lamps extends Room {
		private static final int SIZE = 3;
		private final boolean[] on = new boolean[SIZE * SIZE];
		private final Set<Integer> solution = new HashSet<>();

		Lamps(Run run, Random random) { super(run, random); }

		@Override String title() { return "Лампы"; }

		@Override String goal() {
			int lit = 0;
			for (boolean b : on) if (b) lit++;
			return "Зажги все лампы: " + lit + "/" + on.length + ". Нажатие меняет и соседей";
		}

		@Override void build() {
			java.util.Arrays.fill(on, true);
			// Запутываем настоящими нажатиями, поэтому решение есть всегда.
			List<Integer> all = new ArrayList<>();
			for (int i = 0; i < on.length; i++) all.add(i);
			Collections.shuffle(all, random);
			for (int i : all.subList(0, 3 + run.game.difficulty.level)) {
				press(i);
				solution.add(i);
			}
			for (int i = 0; i < on.length; i++) run.fill(lx(i), 1, lz(i), lx(i), 1, lz(i), run.style()[2]);
			draw();
		}

		private static int lx(int i) { return (i % SIZE - 1) * 4; }
		private static int lz(int i) { return (i / SIZE - 1) * 4 + 1; }

		private void press(int i) {
			int a = i % SIZE, b = i / SIZE;
			for (int[] d : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
				int x = a + d[0], z = b + d[1];
				if (x >= 0 && z >= 0 && x < SIZE && z < SIZE) on[z * SIZE + x] ^= true;
			}
		}

		private void draw() {
			for (int i = 0; i < on.length; i++) run.set(lx(i), 2, lz(i), on[i] ? "ochre_froglight" : "coal_block");
		}

		@Override void use(Hero h, BlockPos pos) {
			for (int i = 0; i < on.length; i++) {
				if (!pos.equals(run.pos(lx(i), 2, lz(i))) && !pos.equals(run.pos(lx(i), 1, lz(i)))) continue;
				press(i);
				if (!solution.remove(i)) solution.add(i);
				draw();
				run.game.soundAt(Vec3.atCenterOf(pos), "block.lever.click", on[i] ? 1.2 : 0.8);
			}
		}

		@Override void tick() {
			boolean all = true;
			for (boolean b : on) all &= b;
			if (all) {
				done = true;
				return;
			}
			// Чтобы нельзя было думать вечно.
			if (t % 900 == 899) for (int i = 0; i < 1 + run.heroes.size(); i++) run.wave(random, run.at(random.nextInt(15) - 7, 1, 9));
		}

		@Override void demo(Hero h) {
			if (!solution.isEmpty()) {
				int i = solution.iterator().next();
				run.game.useBlock(run.game.player(h), run.pos(lx(i), 2, lz(i)));
			}
		}
	}

	/** Вода поднимается, вентили на разной высоте. */
	static final class Flood extends Room {
		private final List<BlockPos> valves = new ArrayList<>();
		private int water;

		Flood(Run run, Random random) { super(run, random); }

		@Override String title() { return "Затопление"; }
		@Override String goal() { return "Закрой вентили, вода поможет достать верхние: осталось " + valves.size(); }

		@Override void build() {
			int[] heights = {1, 2, 4, 5, 7, 8};
			List<int[]> spots = new ArrayList<>(List.of(new int[] {-10, -4}, new int[] {-10, 5}, new int[] {10, -4}, new int[] {10, 5},
					new int[] {-4, 10}, new int[] {5, 10}, new int[] {0, 3}, new int[] {-5, 0}, new int[] {6, 0}));
			Collections.shuffle(spots, random);
			for (int i = 0; i < heights.length; i++) {
				int[] s = spots.get(i);
				run.fill(s[0], 1, s[1], s[0], heights[i], s[1], run.style()[1]);
				run.set(s[0], heights[i], s[1], "redstone_block");
				valves.add(run.pos(s[0], heights[i], s[1]));
			}
		}

		@Override void use(Hero h, BlockPos pos) {
			if (!valves.remove(pos)) return;
			run.tower.level.setBlock(pos, Tower.state("lapis_block"), Tower.QUIET);
			run.game.soundAt(Vec3.atCenterOf(pos), "block.iron_trapdoor.close", 0.8);
		}

		@Override void tick() {
			int every = 120 - 15 * run.game.difficulty.level;
			if (t % every == every - 1 && water < 9) {
				water++;
				for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) if (run.get(x, water, z).isAir()) run.set(x, water, z, "water");
				for (Hero h : run.playing()) run.game.cmd.sound(h.name, "ambient.underwater.enter", 1);
			}
			if (water >= 3 && t % 500 == 250) for (int i = 0; i < 1 + run.heroes.size() / 2; i++)
				run.mob("drowned", run.at(random.nextInt(15) - 7, 2, random.nextInt(15) - 7), 16, 3, 0.25, "");
			if (water == 9 && t % 100 == 0) for (Hero h : run.playing()) {
				run.game.cmd.bar(h.name, "Давление растёт!");
				run.game.hurt(h, 3);
			}
			if (valves.isEmpty()) {
				for (int y = 9; y >= 1; y--) for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++)
					if (!run.get(x, y, z).getFluidState().isEmpty()) run.set(x, y, z, "air");
				done = true;
			}
		}

		@Override void demo(Hero h) {
			if (!valves.isEmpty()) run.game.useBlock(run.game.player(h), valves.get(0));
		}
	}

	/** Три двери с надписями, правдива ровно одна надпись. */
	static final class Liars extends Room {
		private static final int[] X = {-7, 0, 7};
		private static final String[] NAME = {"левой", "средней", "правой"};
		private final List<Entity> texts = new ArrayList<>();
		private int prize;
		private int round;
		private int readyAt;

		Liars(Run run, Random random) { super(run, random); }

		@Override String title() { return "Три двери"; }
		@Override String goal() { return "Раунд " + Math.min(3, round + 1) + "/3. Правдива только ОДНА надпись. Встань у верной двери"; }

		@Override void build() {
			for (int x : X) {
				run.fill(x - 2, 1, 9, x + 2, 5, 9, run.style()[2].equals("sea_lantern") ? "prismarine_bricks" : run.style()[2]);
				run.fill(x - 1, 1, 9, x + 1, 3, 9, "dark_oak_planks");
				for (int dx = -1; dx <= 1; dx++) run.set(x + dx, 0, 7, "gold_block");
			}
			next();
		}

		/** Надпись i: {дверь, верно ли что приз там}. */
		private static boolean says(int[] s, int prize) {
			return (s[0] == prize) == (s[1] == 1);
		}

		private void next() {
			int[][] s = new int[3][];
			while (true) {
				for (int i = 0; i < 3; i++) s[i] = new int[] {random.nextInt(3), random.nextInt(2)};
				int found = -1, count = 0;
				for (int p = 0; p < 3; p++) {
					int truths = 0;
					for (int[] one : s) if (says(one, p)) truths++;
					if (truths == 1) {
						found = p;
						count++;
					}
				}
				boolean same = s[0][0] == s[1][0] && s[0][1] == s[1][1] || s[1][0] == s[2][0] && s[1][1] == s[2][1] || s[0][0] == s[2][0] && s[0][1] == s[2][1];
				if (count == 1 && !same) {
					prize = found;
					break;
				}
			}
			for (Entity e : texts) if (e != null) e.discard();
			texts.clear();
			for (int i = 0; i < 3; i++) {
				String where = s[i][0] == i ? "за этой дверью" : "за " + NAME[s[i][0]] + " дверью";
				texts.add(run.text(run.at(X[i], 4.3, 8.2), s[i][1] == 1 ? "Выход " + where : "Выхода нет " + where, "yellow"));
			}
			readyAt = t + 60;
		}

		@Override void tick() {
			if (t < readyAt || !run.mobs().isEmpty()) return;
			int chosen = -1;
			for (int i = 0; i < 3; i++) {
				boolean all = true;
				for (Hero h : run.playing()) {
					Vec3 at = run.local(run.game.player(h));
					if (Math.abs(at.x - X[i]) > 1.6 || at.z < 6.3) all = false;
				}
				if (all) chosen = i;
			}
			if (chosen < 0) return;
			if (chosen == prize) {
				for (Hero h : run.playing()) run.game.cmd.sound(h.name, "entity.player.levelup", 1.2);
				if (++round == 3) {
					done = true;
					return;
				}
			} else {
				for (Hero h : run.playing()) {
					run.game.cmd.title(h.name, "red", "Обман!", "За дверью ждали");
					run.game.cmd.sound(h.name, "entity.evoker.prepare_summon", 1);
				}
				int n = 1 + run.heroes.size() + run.game.difficulty.level;
				for (int i = 0; i < n; i++) run.wave(random, run.at(X[chosen] + random.nextInt(3) - 1, 1, 6));
			}
			for (Hero h : run.playing()) run.place(h);
			next();
		}

		@Override void demo(Hero h) {
			if (!run.mobs().isEmpty()) run.game.botHit(h, run.mobs().get(0), 14);
			else if (t >= readyAt) run.game.botMove(h, run.at(X[prize], 1, 7));
		}
	}
}
