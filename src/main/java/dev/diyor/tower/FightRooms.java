package dev.diyor.tower;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Боевые комнаты. */
final class FightRooms {
	private FightRooms() {}

	abstract static class Fight extends Room {
		Fight(Run run, Random random) { super(run, random); }

		@Override boolean combat() { return true; }

		Vec3 edge() {
			int side = random.nextInt(3);
			double a = random.nextInt(17) - 8;
			return side == 0 ? run.at(a, 1, 9) : run.at(side == 1 ? -9 : 9, 1, Math.max(-4, a));
		}

		int count(double base) {
			return (int) Math.round((base + run.floor * 0.22) * (0.65 + 0.35 * run.heroes.size()) * (0.8 + 0.2 * run.game.difficulty.health));
		}

		@Override void demo(Hero h) {
			if (!run.mobs().isEmpty()) run.game.botHit(h, run.mobs().get(0), 14);
		}
	}

	/** Три волны врагов. */
	static final class Waves extends Fight {
		private int wave;
		private int nextAt = 30;

		Waves(Run run, Random random) { super(run, random); }

		@Override String title() { return "Волны"; }
		@Override String goal() { return "Волна " + Math.min(3, Math.max(1, wave)) + "/3. Врагов: " + run.mobs().size(); }

		@Override void build() {
			for (int x : new int[] {-5, 5}) for (int z : new int[] {-4, 4}) run.fill(x, 1, z, x, 3, z, run.style()[2]);
		}

		@Override void tick() {
			if (!run.mobs().isEmpty() || t < nextAt) return;
			if (wave == 3) {
				done = true;
				return;
			}
			wave++;
			int n = count(2.5 + wave);
			for (int i = 0; i < n; i++) run.wave(random, edge());
			for (Hero h : run.playing()) run.game.cmd.sound(h.name, "event.raid.horn", 1);
			nextAt = t + 40;
		}
	}

	/** Не дать врагам разбить кристалл. */
	static final class Crystal extends Fight {
		private static final int TIME = 20 * 45;
		private double health = 100;
		private Entity label;

		Crystal(Run run, Random random) { super(run, random); }

		@Override String title() { return "Защита кристалла"; }
		@Override String goal() { return "Кристалл " + (int) Math.ceil(health) + "%. Продержись " + Math.max(0, (TIME - t) / 20) + " с"; }

		@Override void build() {
			run.fill(-1, 1, -1, 1, 1, 1, run.style()[2]);
			run.fill(0, 2, 0, 0, 3, 0, "amethyst_block");
			for (int[] c : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) run.set(c[0], 2, c[1], "sea_lantern");
		}

		@Override void tick() {
			if (t % 200 == 30 && t < TIME - 100 && run.mobs().size() < 12) {
				int n = Math.max(2, count(2.0) - run.floor / 4);
				for (int i = 0; i < n; i++) run.wave(random, edge());
			}
			Vec3 c = run.at(0, 1, 0);
			int attackers = 0;
			for (LivingEntity m : run.mobs()) {
				if (!(m instanceof Mob mob)) continue;
				Hero near = run.nearest(m.position());
				boolean busy = near != null && run.game.player(near).position().distanceTo(m.position()) < 3.5;
				if (!busy && t % 10 == 0) {
					mob.setTarget(null);
					mob.getNavigation().moveTo(c.x, c.y, c.z, 1.0);
				}
				if (t % 20 == 0 && m.position().distanceTo(c) < 3.4 && attackers++ < 4) {
					health -= 0.8 * run.game.difficulty.damage;
					if (t % 40 == 0) run.game.soundAt(c, "block.amethyst_block.hit", 0.7);
				}
			}
			if (health <= 0) {
				for (LivingEntity m : List.copyOf(run.mobs())) m.discard();
				run.game.boom(c);
				for (Hero h : run.playing()) {
					run.game.cmd.title(h.name, "red", "Кристалл разбит!", "Время откатилось на 10 секунд");
					run.game.hurt(h, 8);
				}
				health = 100;
				t = Math.max(0, t - 200);
			} else if (t >= TIME) {
				done = true;
			}
		}
	}

	/** Турели стреляют, пока их не выключат. */
	static final class Turrets extends Fight {
		private record Bolt(Entity body, Vec3 speed, int until) {}

		private final List<BlockPos> active = new ArrayList<>();
		private final List<Bolt> bolts = new ArrayList<>();

		Turrets(Run run, Random random) { super(run, random); }

		@Override String title() { return "Турели"; }
		@Override String goal() { return "Выключи турели правым кликом: осталось " + active.size(); }

		@Override void build() {
			for (int[] c : new int[][] {{-8, 0}, {8, 0}, {-6, 8}, {6, 8}, {0, 4}}) {
				run.fill(c[0], 1, c[1], c[0], 1, c[1], run.style()[2]);
				run.set(c[0], 2, c[1], "redstone_block");
				run.set(c[0], 3, c[1], "observer");
				active.add(run.pos(c[0], 2, c[1]));
			}
			for (int i = 0; i < 7; i++) {
				int x = random.nextInt(15) - 7, z = random.nextInt(11) - 5;
				if (run.get(x, 1, z).isAir() && Math.abs(x) != 8) run.fill(x, 1, z, x, 2, z, run.style()[1]);
			}
		}

		@Override void use(Hero h, BlockPos pos) {
			BlockPos hit = active.contains(pos) ? pos : active.contains(pos.below()) ? pos.below() : active.contains(pos.above()) ? pos.above() : null;
			if (hit == null) return;
			active.remove(hit);
			run.tower.level.setBlock(hit, Tower.state("coal_block"), Tower.QUIET);
			run.game.soundAt(Vec3.atCenterOf(hit), "block.beacon.deactivate", 1.4);
		}

		@Override void tick() {
			if (t % 160 == 40 && !active.isEmpty()) for (int i = 0; i < count(1); i++) run.wave(random, edge());
			for (int i = 0; i < active.size(); i++) {
				if ((t + i * 13) % 65 != 0) continue;
				Vec3 from = Vec3.atCenterOf(active.get(i)).add(0, 1.3, 0);
				Hero h = run.nearest(from);
				if (h == null) continue;
				Vec3 dir = run.game.player(h).position().add(0, 0.9, 0).subtract(from).normalize();
				Entity body = run.box(from.add(dir.scale(0.8)), "magma_block", -0.15, -0.15, -0.15, 0.3, 0.3, 0.3);
				if (body != null) bolts.add(new Bolt(body, dir.scale(0.55), t + 60));
				run.game.soundAt(from, "entity.blaze.shoot", 1.5);
			}
			for (Bolt b : List.copyOf(bolts)) {
				Vec3 at = b.body().position().add(b.speed());
				boolean end = t > b.until() || !run.tower.level.getBlockState(BlockPos.containing(at.x, at.y, at.z)).isAir();
				for (Hero h : run.playing())
					if (run.game.player(h).position().add(0, 0.9, 0).distanceTo(at) < 0.95) {
						run.game.hurt(h, 4);
						end = true;
					}
				b.body().setPos(at.x, at.y, at.z);
				if (end) {
					b.body().discard();
					bolts.remove(b);
				}
			}
			if (active.isEmpty() && run.mobs().isEmpty()) {
				done = true;
			}
		}

		@Override void demo(Hero h) {
			if (!active.isEmpty()) run.game.useBlock(run.game.player(h), active.get(0));
			else super.demo(h);
		}
	}

	/** Один сильный враг со способностями. */
	static final class Elite extends Fight {
		private LivingEntity elite;

		Elite(Run run, Random random) { super(run, random); }

		@Override String title() { return "Элита"; }
		@Override String goal() { return elite == null ? "Приготовься" : "Победи: здоровье " + (int) Math.ceil(Math.max(0, elite.getHealth())); }

		@Override void build() {
			for (int[] c : new int[][] {{-6, 0}, {6, 0}, {0, 6}}) run.fill(c[0], 1, c[1], c[0], 2, c[1], run.style()[2]);
		}

		@Override void tick() {
			if (t == 30) {
				double hp = 70 * (0.6 + 0.4 * run.heroes.size());
				String type = random.nextBoolean() ? "wither_skeleton" : "vindicator";
				elite = run.mob(type, run.at(0, 1, 4), hp, 1, 0.3, "{id:\"minecraft:scale\",base:1.5d},{id:\"minecraft:knockback_resistance\",base:0.7d}],"
						+ "CustomName:\"Элитный страж\",CustomNameVisible:1b,equipment:{mainhand:{id:\"minecraft:diamond_axe\",count:1}}");
			}
			if (elite == null) return;
			if (!elite.isAlive()) {
				if (run.mobs().isEmpty()) done = true;
				return;
			}
			if (t % 90 != 0) return;
			Hero h = run.anyone(random);
			if (h == null) return;
			Vec3 target = run.game.player(h).position();
			switch (random.nextInt(3)) {
				case 0 -> {
					Vec3 d = target.subtract(elite.position());
					elite.setDeltaMovement(new Vec3(d.x * 0.16, 0.55, d.z * 0.16));
					run.plate(target, 2, 32, 6, false);
				}
				case 1 -> {
					if (run.mobs().size() < 6) for (int i = 0; i < count(1); i++) run.wave(random, edge());
				}
				default -> {
					for (Hero each : run.playing()) run.plate(run.game.player(each).position(), 1.6, 34, 5, true);
				}
			}
		}
	}
}
