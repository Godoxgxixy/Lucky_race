package dev.diyor.tower;

import java.util.Random;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Боссы 5 и 10 этажей. Все сильные атаки видны заранее по красным меткам. */
final class Bosses {
	private Bosses() {}

	abstract static class Boss extends FightRooms.Fight {
		LivingEntity body;
		int phase = 1;

		Boss(Run run, Random random) { super(run, random); }

		abstract LivingEntity summon(double players);
		abstract void attack();

		private String bar() { return "trialtower:boss_" + run.index; }

		@Override String goal() { return body == null ? "Приготовься к бою" : "Фаза " + phase + ". Уходи с красных меток!"; }

		@Override void tick() {
			if (t == 60) {
				body = summon(0.55 + 0.45 * run.heroes.size());
				if (body == null) {
					done = true;
					return;
				}
				run.game.cmd.run("bossbar add %s %s", bar(), Cmd.quote(title()));
				run.game.cmd.run("bossbar set %s color red", bar());
				run.game.cmd.run("bossbar set %s style notched_6", bar());
			}
			if (body == null) return;
			if (!body.isAlive()) {
				run.game.cmd.run("bossbar remove %s", bar());
				done = true;
				return;
			}
			double part = body.getHealth() / body.getMaxHealth();
			if (t % 10 == 0) {
				run.game.cmd.run("bossbar set %s max 1000", bar());
				run.game.cmd.run("bossbar set %s value %d", bar(), (int) Math.ceil(part * 1000));
				String who = "@a[x=" + (run.cx() - 14) + ",y=" + (run.fy() - 2) + ",z=" + (run.cz() - 14) + ",dx=28,dy=16,dz=28]";
				run.game.cmd.run("execute in minecraft:overworld run bossbar set " + bar() + " players " + who);
			}
			int now = part > 0.66 ? 1 : part > 0.33 ? 2 : 3;
			if (now > phase) {
				phase = now;
				onPhase();
				for (Hero h : run.playing()) {
					run.game.cmd.title(h.name, "red", "Фаза " + phase, "");
					run.game.cmd.sound(h.name, "entity.ender_dragon.growl", 0.8);
				}
			}
			int pause = 75 - phase * 10 - run.game.difficulty.ordinal() * 6;
			if (t % pause == 0) attack();
		}

		void onPhase() {}

		void underEveryone(double radius, float damage, boolean lightning) {
			for (Hero h : run.playing()) {
				Vec3 p = run.game.player(h).position();
				run.plate(new Vec3(p.x, run.fy() + 1, p.z), radius, 26, damage, lightning);
			}
		}

		@Override void demo(Hero h) {
			if (body == null || !body.isAlive()) return;
			run.game.botMove(h, run.safeSpot(random, body.position()));
			run.game.botHit(h, body, 16);
		}
	}

	/** Железный страж: рывки, удары по полу, шестерни. */
	static final class Guardian extends Boss {
		Guardian(Run run, Random random) { super(run, random); }

		@Override String title() { return "Страж механизмов"; }

		@Override void build() {
			for (int x : new int[] {-7, 7}) for (int z : new int[] {-5, 6}) {
				run.fill(x, 1, z, x, 4, z, "polished_deepslate");
				run.set(x, 5, z, "ochre_froglight");
			}
		}

		@Override LivingEntity summon(double players) {
			return run.mob("iron_golem", run.at(0, 1, 4), 170 * players, 8, 0.27,
					"{id:\"minecraft:scale\",base:1.4d},{id:\"minecraft:knockback_resistance\",base:1.0d}],CustomName:\"Страж механизмов\"");
		}

		@Override void onPhase() {
			for (int i = 0; i < count(1.5); i++) run.wave(random, edge());
		}

		@Override void attack() {
			switch (random.nextInt(3)) {
				case 0 -> {
					Hero h = run.anyone(random);
					if (h == null) return;
					ServerPlayer p = run.game.player(h);
					Vec3 d = p.position().subtract(body.position());
					Vec3 flat = new Vec3(d.x, 0, d.z).normalize().scale(1.1);
					// Дорожка меток по пути рывка.
					for (int i = 1; i <= 4; i++) {
						Vec3 at = body.position().add(d.scale(i / 4.0));
						run.plate(new Vec3(at.x, run.fy() + 1, at.z), 1.3, 22, 7, false);
					}
					run.game.later(18, () -> { if (body.isAlive()) body.setDeltaMovement(new Vec3(flat.x, 0.35, flat.z)); });
				}
				case 1 -> underEveryone(2.2, 6, false);
				default -> {
					// Крест через центр: безопасны углы.
					for (int i = -9; i <= 9; i += 3) {
						Vec3 a = run.at(i, 1, 0), b = run.at(0, 1, i);
						run.plate(a, 1.5, 30, 6, false);
						if (i != 0) run.plate(b, 1.5, 30, 6, false);
					}
				}
			}
		}
	}

	/** Хозяин башни: три фазы, призыв, молнии, полосы на полу. */
	static final class Host extends Boss {
		Host(Run run, Random random) { super(run, random); }

		@Override String title() { return "Хозяин башни"; }

		@Override void build() {
			for (int k = 0; k < 8; k++) {
				double a = Math.PI * k / 4;
				int x = (int) Math.round(Math.cos(a) * 9), z = (int) Math.round(Math.sin(a) * 9);
				if (z < -5) continue;
				run.fill(x, 1, z, x, 5, z, "crying_obsidian");
				run.set(x, 6, z, "shroomlight");
			}
		}

		@Override LivingEntity summon(double players) {
			return run.mob("wither_skeleton", run.at(0, 1, 4), 230 * players, 3, 0.29,
					"{id:\"minecraft:scale\",base:1.8d},{id:\"minecraft:knockback_resistance\",base:1.0d}],CustomName:\"Хозяин башни\","
					+ "equipment:{mainhand:{id:\"minecraft:netherite_sword\",count:1},head:{id:\"minecraft:golden_helmet\",count:1},chest:{id:\"minecraft:netherite_chestplate\",count:1}}");
		}

		@Override void onPhase() {
			Vec3 c = run.at(0, 1, 0);
			body.teleportTo(c.x, c.y, c.z);
			for (int i = 0; i < count(phase); i++) run.wave(random, edge());
		}

		@Override void attack() {
			int kind = random.nextInt(phase == 1 ? 2 : phase == 2 ? 4 : 5);
			switch (kind) {
				case 0 -> underEveryone(1.8, 7, true);
				case 1 -> {
					boolean alongX = random.nextBoolean();
					int shift = random.nextInt(2);
					// Полосы через одну: встань между ними.
					for (int i = -2; i <= 2; i++) if ((i & 1) == shift) for (int k = -2; k <= 2; k++)
						run.plate(alongX ? run.at(k * 4.2, 1, i * 4.2) : run.at(i * 4.2, 1, k * 4.2), 2.1, 34, 8, false);
				}
				case 2 -> {
					Hero h = run.anyone(random);
					if (h == null) return;
					ServerPlayer p = run.game.player(h);
					Vec3 behind = p.position().subtract(p.getLookAngle().scale(2.5));
					double x = Math.max(run.cx() - 8.5, Math.min(run.cx() + 9.5, behind.x)), z = Math.max(run.cz() - 8.5, Math.min(run.cz() + 9.5, behind.z));
					run.game.soundAt(body.position(), "entity.enderman.teleport", 0.6);
					body.teleportTo(x, run.fy() + 1, z);
					run.plate(new Vec3(x, run.fy() + 1, z), 2.4, 20, 7, false);
				}
				case 3 -> {
					if (run.mobs().size() < 7) for (int i = 0; i < count(1); i++) run.wave(random, edge());
				}
				default -> {
					for (int i = 0; i < 3; i++) run.game.later(i * 16, () -> {
						if (run.room == this && body.isAlive() && run.stage == Run.Stage.ROOM) underEveryone(1.5, 6, true);
					});
				}
			}
		}
	}
}
