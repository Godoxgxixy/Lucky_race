package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Что делают особые предметы. */
final class Powers {
	private static final class Shot {
		final Entity chicken;
		final Racer owner;
		final Vec3 speed;
		int ticks;

		Shot(Entity chicken, Racer owner, Vec3 speed) {
			this.chicken = chicken;
			this.owner = owner;
			this.speed = speed;
		}
	}

	private record Aim(Vec3 point, Racer target, boolean block) {}

	private final Game game;
	private final Random random;
	private final List<Shot> shots = new ArrayList<>();

	Powers(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	/** Возвращает false, если предмет не сработал: тогда заряд и перезарядка не тратятся. */
	boolean use(Racer r, ServerPlayer p, Power power) {
		return switch (power) {
			case HOOK -> hook(r, p);
			case CHICKEN_CANNON -> chicken(r, p);
			case REWIND_CLOCK -> rewind(r, p);
			case ROCKET_PACK -> rocket(r, p);
			case POCKET_BRIDGE -> bridge(r, p);
			case CLOUD_JAR -> cloud(r, p);
			case THUNDER_HAMMER -> hammer(r, p);
			case FROST_STAFF -> frost(r, p);
			case THIEF_GLOVE -> steal(r, p);
			case CASINO_SWORD, VAMPIRE_SCYTHE -> false;
		};
	}

	private Aim aim(Racer self, ServerPlayer p, double range) {
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getLookAngle();
		for (double d = 1; d <= range; d += 0.25) {
			Vec3 at = eye.add(look.scale(d));
			for (Racer other : game.racers()) {
				if (other == self || !other.alive) continue;
				ServerPlayer o = game.player(other);
				if (o != null && o.position().add(0, 0.9, 0).distanceTo(at) < 1.2) return new Aim(at, other, false);
			}
			if (!game.level().getBlockState(BlockPos.containing(at.x, at.y, at.z)).isAir()) return new Aim(at, null, true);
		}
		return new Aim(eye.add(look.scale(range)), null, false);
	}

	private boolean hook(Racer r, ServerPlayer p) {
		Aim aim = aim(r, p, 28);
		if (aim.target() != null) {
			ServerPlayer o = game.player(aim.target());
			Vec3 pull = p.position().subtract(o.position()).normalize().scale(1.3);
			game.push(o, new Vec3(pull.x, 0.45, pull.z));
			game.cmd.tell(aim.target().name, "yellow", r.name + " зацепил тебя крюком!");
		} else if (aim.block()) {
			Vec3 way = aim.point().subtract(p.position());
			double power = Math.min(2.0, 0.6 + way.length() * 0.08);
			Vec3 pull = way.normalize().scale(power);
			game.push(p, new Vec3(pull.x, Math.max(0.5, pull.y + 0.35), pull.z));
		} else {
			game.cmd.bar(r.name, "Крюк никуда не попал");
			return false;
		}
		game.cmd.sound(r.name, "entity.fishing_bobber.throw", 0.7);
		return true;
	}

	private boolean chicken(Racer r, ServerPlayer p) {
		Entity chicken = EntityTypes.CHICKEN.create(game.level(), EntitySpawnReason.COMMAND);
		if (chicken == null) return false;
		Vec3 look = p.getLookAngle();
		Vec3 from = p.getEyePosition().add(look);
		chicken.setPos(from.x, from.y - 0.3, from.z);
		chicken.setNoGravity(true);
		game.level().addFreshEntity(chicken);
		shots.add(new Shot(chicken, r, look.scale(1.3)));
		game.cmd.sound(r.name, "entity.chicken.hurt", 0.7);
		return true;
	}

	private boolean rewind(Racer r, ServerPlayer p) {
		Racer.Moment m = r.history.peekFirst();
		if (m == null) return false;
		game.cmd.tp(r.name, m.x(), m.y(), m.z(), m.yaw(), m.pitch());
		game.push(p, Vec3.ZERO);
		if (m.health() > p.getHealth()) p.setHealth(Math.min(m.health(), p.getMaxHealth()));
		r.history.clear();
		game.cmd.sound(r.name, "entity.enderman.teleport", 0.6);
		return true;
	}

	private boolean rocket(Racer r, ServerPlayer p) {
		Vec3 look = p.getLookAngle();
		game.push(p, new Vec3(look.x * 1.7, Math.max(0.35, look.y * 1.1), look.z * 1.7));
		game.cmd.sound(r.name, "entity.firework_rocket.launch", 1);
		return true;
	}

	private boolean bridge(Racer r, ServerPlayer p) {
		double yaw = Math.toRadians(p.getYRot());
		double dx = -Math.sin(yaw);
		double dz = Math.cos(yaw);
		int y = p.blockPosition().getY() - 1;
		boolean placed = false;
		for (int i = 1; i <= 8; i++)
			placed |= game.temp(BlockPos.containing(p.getX() + dx * i, y, p.getZ() + dz * i), "light_blue_stained_glass", 160);
		if (placed) game.cmd.sound(r.name, "block.amethyst_block.chime", 1);
		return placed;
	}

	private boolean cloud(Racer r, ServerPlayer p) {
		Racer target = null;
		double best = 60;
		for (Racer other : game.racers()) {
			ServerPlayer o = game.player(other);
			if (other == r || !other.alive || o == null || other.place > 0 && game.phase() == Game.Phase.RACE) continue;
			double d = o.position().distanceTo(p.position());
			if (d < best) {
				best = d;
				target = other;
			}
		}
		if (target == null) {
			game.cmd.bar(r.name, "Рядом нет соперников");
			return false;
		}
		String name = target.name;
		game.cmd.effect(name, "slowness", 5, 1);
		for (int i = 0; i < 10; i++)
			game.later(i * 10, () -> {
				game.cmd.run("execute at %s run particle minecraft:cloud ~ ~3 ~ 0.6 0.1 0.6 0 12", name);
				game.cmd.run("execute at %s run particle minecraft:falling_water ~ ~2.7 ~ 0.5 0.1 0.5 0 15", name);
			});
		game.cmd.tell(name, "yellow", r.name + " наслал на тебя тучу!");
		game.cmd.sound(name, "weather.rain", 1);
		return true;
	}

	private boolean hammer(Racer r, ServerPlayer p) {
		game.push(p, new Vec3(p.getLookAngle().x * 0.4, 0.9, p.getLookAngle().z * 0.4));
		r.slamAt = game.now() + 6;
		return true;
	}

	private void slam(Racer r, ServerPlayer p) {
		r.slamAt = -1;
		game.cmd.run("execute at %s run particle minecraft:explosion ~ ~0.3 ~ 2 0.2 2 0 12", r.name);
		game.cmd.sound(r.name, "entity.lightning_bolt.impact", 0.8);
		for (Racer other : game.racers()) {
			ServerPlayer o = game.player(other);
			if (other == r || !other.alive || o == null) continue;
			Vec3 away = o.position().subtract(p.position());
			if (away.length() > 5) continue;
			if (game.phase() == Game.Phase.BATTLE) game.hurt(o, p, 6);
			Vec3 dir = new Vec3(away.x, 0, away.z).normalize().scale(1.1);
			game.push(o, new Vec3(dir.x, 0.6, dir.z));
		}
	}

	private boolean frost(Racer r, ServerPlayer p) {
		Aim aim = aim(r, p, 20);
		if (aim.target() == null) {
			game.cmd.bar(r.name, "Мимо!");
			game.cmd.sound(r.name, "block.glass.break", 1.6);
			return true;
		}
		String name = aim.target().name;
		game.cmd.effect(name, "slowness", 2, 6);
		game.cmd.effect(name, "mining_fatigue", 2, 2);
		game.cmd.run("execute at %s run particle minecraft:snowflake ~ ~1 ~ 0.4 0.8 0.4 0.02 60", name);
		game.cmd.tell(name, "aqua", r.name + " заморозил тебя!");
		game.cmd.sound(name, "block.glass.break", 0.8);
		return true;
	}

	private boolean steal(Racer r, ServerPlayer p) {
		Aim aim = aim(r, p, 5);
		if (aim.target() == null) {
			game.cmd.bar(r.name, "Подойди к сопернику ближе");
			return false;
		}
		Inventory bag = game.player(aim.target()).getInventory();
		int held = bag.getSelectedSlot();
		ItemStack stack = bag.getItem(held).copy();
		if (stack.isEmpty()) {
			game.cmd.bar(r.name, "У него пустые руки");
			return false;
		}
		// Предмет не пропадает, а улетает в глубину инвентаря жертвы.
		int to = 9 + random.nextInt(27);
		ItemStack other = bag.getItem(to).copy();
		bag.setItem(to, stack);
		bag.setItem(held, other);
		game.cmd.tell(aim.target().name, "yellow", r.name + " выбил предмет у тебя из рук! Он в инвентаре.");
		game.cmd.sound(r.name, "entity.item.pickup", 0.5);
		return true;
	}

	/** Меч-казино и коса вампира бьют своим уроном. */
	boolean melee(Racer r, ServerPlayer p, ServerPlayer target, Power power) {
		if (power != Power.CASINO_SWORD && power != Power.VAMPIRE_SCYTHE) return false;
		if (game.now() < r.nextMelee) return true;
		r.nextMelee = game.now() + 12;
		if (power == Power.CASINO_SWORD) {
			int damage = 1 + random.nextInt(12);
			game.hurt(target, p, damage);
			game.cmd.bar(r.name, damage == 12 ? "ДЖЕКПОТ! 12" : "Выпало: " + damage);
			game.cmd.sound(r.name, "block.note_block.bell", 0.6 + damage * 0.1);
		} else if (game.hurt(target, p, 6)) {
			p.heal(2);
			game.cmd.run("execute at %s run particle minecraft:heart ~ ~2 ~ 0.3 0.2 0.3 0 3", r.name);
		}
		return true;
	}

	void tick() {
		for (Racer r : game.racers()) {
			ServerPlayer p = game.player(r);
			if (p != null && r.slamAt >= 0 && game.now() >= r.slamAt && p.onGround()) slam(r, p);
		}
		for (Iterator<Shot> it = shots.iterator(); it.hasNext();) {
			Shot s = it.next();
			if (s.chicken.isRemoved()) {
				it.remove();
				continue;
			}
			s.chicken.setDeltaMovement(s.speed);
			boolean boom = ++s.ticks > 45 || s.ticks > 2 && (s.chicken.horizontalCollision || s.chicken.verticalCollision);
			for (Racer other : game.racers()) {
				ServerPlayer o = game.player(other);
				if (other != s.owner && other.alive && o != null
						&& o.position().add(0, 0.9, 0).distanceTo(s.chicken.position()) < 1.7) boom = true;
			}
			if (boom) {
				explode(s);
				it.remove();
			}
		}
	}

	private void explode(Shot s) {
		Vec3 at = s.chicken.position();
		s.chicken.discard();
		game.cmd.run("execute in minecraft:overworld run particle minecraft:explosion %.2f %.2f %.2f 0.4 0.4 0.4 0 4", at.x, at.y, at.z);
		game.cmd.run("execute in minecraft:overworld positioned %.2f %.2f %.2f run playsound minecraft:entity.generic.explode master @a[distance=..32] ~ ~ ~ 1 1.4", at.x, at.y, at.z);
		ServerPlayer shooter = game.player(s.owner);
		for (Racer other : game.racers()) {
			ServerPlayer o = game.player(other);
			if (other == s.owner || !other.alive || o == null) continue;
			Vec3 away = o.position().add(0, 0.9, 0).subtract(at);
			if (away.length() > 3.2) continue;
			if (shooter != null) game.hurt(o, shooter, 3);
			Vec3 flat = new Vec3(s.speed.x, 0, s.speed.z).normalize().scale(0.8);
			game.push(o, new Vec3(flat.x, 0.5, flat.z));
		}
	}

	void clear() {
		for (Shot s : shots) s.chicken.discard();
		shots.clear();
	}
}
