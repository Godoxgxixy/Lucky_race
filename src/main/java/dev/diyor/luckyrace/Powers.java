package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Что делают особые предметы. */
final class Powers {
	private enum Kind { CHICKEN, ARROW, BOOMERANG, GRENADE, JAR }

	/** Летящий предмет. Полёт считаем сами, чтобы он не зависел от версии игры. */
	private static final class Shot {
		final Kind kind;
		final Entity body;
		Racer owner;
		Vec3 speed;
		boolean magic;
		int ticks;
		int bounces;
		final Set<Racer> hit = new HashSet<>();

		Shot(Kind kind, Entity body, Racer owner, Vec3 speed) {
			this.kind = kind;
			this.body = body;
			this.owner = owner;
			this.speed = speed;
		}
	}

	private record Banana(Vec3 at, Racer owner, Entity body, int readyAt) {}
	private record Aim(Vec3 point, Racer target, boolean block, Banana banana) {}

	private final Game game;
	private final Random random;
	private final List<Shot> shots = new ArrayList<>();
	private final List<Banana> bananas = new ArrayList<>();
	private final List<Entity> decoys = new ArrayList<>();

	Powers(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	/** Возвращает false, если предмет не сработал: тогда заряд и перезарядка не тратятся. */
	boolean use(Racer r, ServerPlayer p, Power power) {
		boolean used = switch (power) {
			case HOOK -> hook(r, p);
			case CHICKEN_CANNON -> chicken(r, p);
			case REWIND_CLOCK -> rewind(r, p);
			case ROCKET_PACK -> rocket(r, p);
			case POCKET_BRIDGE -> bridge(r, p);
			case CLOUD_JAR -> cloud(r, p);
			case BANANA -> banana(r, p);
			case MAGNET -> magnet(r);
			case THUNDER_HAMMER -> hammer(r, p);
			case FROST_STAFF -> frost(r, p);
			case THIEF_GLOVE -> steal(r, p);
			case SURPRISE_BOW -> throwItem(r, p, Kind.ARROW, "minecraft:arrow", 1.9, 0);
			case BOOMERANG -> throwItem(r, p, Kind.BOOMERANG, "luckyrace:boomerang", 0.95, 0);
			case LIGHTNING_JAR -> throwItem(r, p, Kind.JAR, "luckyrace:lightning_jar", 1.0, 0.15);
			case BOUNCE_GRENADE -> throwItem(r, p, Kind.GRENADE, "luckyrace:bounce_grenade", 0.8, 0.2);
			case MIRROR_SHIELD -> mirror(r);
			case DECOY_TOTEM -> decoy(r, p);
			case BUBBLE -> {
				game.cmd.bar(r.name, "Пузырь сработает сам, когда ты упадёшь");
				yield false;
			}
			case CASINO_SWORD, VAMPIRE_SCYTHE -> false;
		};
		if (used) game.progress(r, Task.GADGETS);
		return used;
	}

	private static boolean holds(ServerPlayer p, Power power) {
		return p.getOffhandItem().getItem() instanceof LuckyItem item && item.power == power;
	}

	private Aim aim(Racer self, ServerPlayer p, double range) {
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getLookAngle();
		for (double d = 1; d <= range; d += 0.25) {
			Vec3 at = eye.add(look.scale(d));
			for (Banana b : bananas) if (b.at().distanceTo(at) < 0.8) return new Aim(at, null, false, b);
			Racer near = near(at, self, 1.2);
			if (near != null) return new Aim(at, near, false, null);
			if (!game.level().getBlockState(BlockPos.containing(at.x, at.y, at.z)).isAir()) return new Aim(at, null, true, null);
		}
		return new Aim(eye.add(look.scale(range)), null, false, null);
	}

	private Racer near(Vec3 at, Racer except, double distance) {
		for (Racer other : game.racers()) {
			ServerPlayer o = game.player(other);
			if (other != except && other.alive && o != null && o.position().add(0, 0.9, 0).distanceTo(at) < distance) return other;
		}
		return null;
	}

	// ---------- Гонка ----------

	private boolean hook(Racer r, ServerPlayer p) {
		Aim aim = aim(r, p, 28);
		if (aim.target() != null) {
			ServerPlayer o = game.player(aim.target());
			Vec3 pull = p.position().subtract(o.position()).normalize().scale(1.3);
			game.push(o, new Vec3(pull.x, 0.45, pull.z));
			game.cmd.tell(aim.target().name, "yellow", r.name + " зацепил тебя крюком!");
			game.progress(r, Task.HOOK);
			// Сочетание: крюк и молот в левой руке.
			if (holds(p, Power.THUNDER_HAMMER)) {
				game.cmd.bar(r.name, "Сочетание: притянул и оглушил!");
				game.later(12, () -> { if (game.player(r) != null) slam(r, game.player(r)); });
			}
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
		Shot shot = new Shot(Kind.CHICKEN, chicken, r, look.scale(1.3));
		// Сочетание: лук-сюрприз в левой руке заряжает кур случайным эффектом.
		shot.magic = holds(p, Power.SURPRISE_BOW);
		shots.add(shot);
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
		target.cloudUntil = game.now() + 100;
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

	private boolean banana(Racer r, ServerPlayer p) {
		if (!p.onGround()) {
			game.cmd.bar(r.name, "Банан кладут, стоя на земле");
			return false;
		}
		Vec3 at = p.position().add(0, 0.25, 0);
		bananas.add(new Banana(at, r, item(at, "luckyrace:banana"), game.now() + 25));
		game.cmd.sound(r.name, "block.slime_block.place", 1.3);
		return true;
	}

	private boolean magnet(Racer r) {
		if (r.magnet) {
			game.cmd.bar(r.name, "Магнит уже включён");
			return false;
		}
		r.magnet = true;
		game.cmd.bar(r.name, "Следующая твоя пакость достанется сопернику");
		game.cmd.sound(r.name, "block.beacon.activate", 1.4);
		return true;
	}

	/** Пузырь тратится сам при падении. */
	boolean popBubble(Racer r, ServerPlayer p) {
		Inventory bag = p.getInventory();
		for (int i = 0; i < bag.getContainerSize(); i++) {
			ItemStack stack = bag.getItem(i);
			if (stack.getItem() instanceof LuckyItem item && item.power == Power.BUBBLE) {
				stack.shrink(1);
				game.cmd.title(r.name, "aqua", "Пузырь!", "Он спас тебя от падения");
				game.cmd.effect(r.name, "slow_falling", 2, 0);
				game.cmd.sound(r.name, "block.bubble_column.upwards_inside", 1.2);
				return true;
			}
		}
		return false;
	}

	// ---------- Битва ----------

	private boolean hammer(Racer r, ServerPlayer p) {
		game.push(p, new Vec3(p.getLookAngle().x * 0.4, 0.9, p.getLookAngle().z * 0.4));
		r.slamAt = game.now() + 6;
		return true;
	}

	private void slam(Racer r, ServerPlayer p) {
		r.slamAt = -1;
		game.cmd.run("execute at %s run particle minecraft:explosion ~ ~0.3 ~ 2 0.2 2 0 12", r.name);
		game.cmd.sound(r.name, "entity.lightning_bolt.impact", 0.8);
		hitAround(p.position(), r, 5, 6, 1.1);
	}

	private boolean frost(Racer r, ServerPlayer p) {
		Aim aim = aim(r, p, 20);
		if (aim.banana() != null) {
			// Сочетание: банан и мороз дают огромную скользкую лужу.
			Vec3 at = aim.banana().at();
			remove(aim.banana());
			game.replaceFloor((int) Math.floor(at.x), (int) Math.floor(at.z), 4, "blue_ice", 240);
			game.cmd.bar(r.name, "Сочетание: ледяная лужа!");
			game.cmd.sound(r.name, "block.glass.break", 0.8);
			return true;
		}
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
		if (!disarm(game.player(aim.target()))) {
			game.cmd.bar(r.name, "У него пустые руки");
			return false;
		}
		game.cmd.tell(aim.target().name, "yellow", r.name + " выбил предмет у тебя из рук! Он в инвентаре.");
		game.cmd.sound(r.name, "entity.item.pickup", 0.5);
		return true;
	}

	/** Предмет не пропадает, а улетает в глубину инвентаря. */
	private boolean disarm(ServerPlayer victim) {
		Inventory bag = victim.getInventory();
		int held = bag.getSelectedSlot();
		ItemStack stack = bag.getItem(held).copy();
		if (stack.isEmpty()) return false;
		int to = 9 + random.nextInt(27);
		ItemStack other = bag.getItem(to).copy();
		bag.setItem(to, stack);
		bag.setItem(held, other);
		return true;
	}

	private boolean mirror(Racer r) {
		r.mirrorUntil = game.now() + 60;
		game.cmd.bar(r.name, "3 секунды отражаешь снаряды");
		for (int i = 0; i < 6; i++)
			game.later(i * 10, () -> game.cmd.run("execute at %s run particle minecraft:end_rod ~ ~1 ~ 0.6 0.8 0.6 0 10", r.name));
		game.cmd.sound(r.name, "block.beacon.activate", 1.8);
		return true;
	}

	private boolean decoy(Racer r, ServerPlayer p) {
		Entity copy = game.spawn("mannequin", p.position(), "profile:{name:\"" + r.name + "\"}");
		if (copy != null) {
			decoys.add(copy);
			game.later(120, copy::discard);
		}
		game.cmd.effect(r.name, "invisibility", 3, 0);
		game.cmd.effect(r.name, "speed", 3, 1);
		game.cmd.run("execute at %s run particle minecraft:poof ~ ~1 ~ 0.4 0.6 0.4 0.02 25", r.name);
		game.cmd.sound(r.name, "entity.illusioner.mirror_move", 1);
		return true;
	}

	private Entity item(Vec3 at, String id) {
		return game.spawn("item_display", at, "item:{id:\"" + id + "\",count:1},teleport_duration:2,billboard:\"center\"");
	}

	private boolean throwItem(Racer r, ServerPlayer p, Kind kind, String id, double speed, double up) {
		Vec3 look = p.getLookAngle();
		Vec3 from = p.getEyePosition().add(look.scale(0.8));
		Entity body = item(from, id);
		if (body == null) return false;
		shots.add(new Shot(kind, body, r, look.scale(speed).add(0, up, 0)));
		game.cmd.sound(r.name, kind == Kind.ARROW ? "entity.arrow.shoot" : "entity.snowball.throw", 0.8);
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

	// ---------- Полёт и попадания ----------

	void tick() {
		for (Racer r : List.copyOf(game.racers())) {
			ServerPlayer p = game.player(r);
			if (p != null && r.slamAt >= 0 && game.now() >= r.slamAt && p.onGround()) slam(r, p);
		}
		for (Banana b : List.copyOf(bananas)) {
			if (game.now() < b.readyAt()) continue;
			for (Racer victim : game.racers()) {
				ServerPlayer v = game.player(victim);
				if (v == null || !victim.alive || v.position().distanceTo(b.at()) > 0.9) continue;
				slip(b, victim, v);
				break;
			}
		}
		for (Iterator<Shot> it = shots.iterator(); it.hasNext();) {
			Shot s = it.next();
			s.ticks++;
			if (s.body.isRemoved() || (s.kind == Kind.CHICKEN ? flyChicken(s) : fly(s))) {
				s.body.discard();
				it.remove();
			}
		}
	}

	private void slip(Banana b, Racer victim, ServerPlayer v) {
		remove(b);
		Vec3 look = v.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0, look.z).normalize().scale(1.1);
		game.push(v, new Vec3(flat.x, 0.3, flat.z));
		disarm(v);
		game.cmd.title(victim.name, "yellow", "Банан!", victim == b.owner() ? "Свой же..." : "Привет от " + b.owner().name);
		game.cmd.sound(victim.name, "entity.slime.squish", 1.5);
		if (victim != b.owner()) game.progress(b.owner(), Task.BANANA);
	}

	private void remove(Banana b) {
		bananas.remove(b);
		if (b.body() != null) b.body().discard();
	}

	private boolean flyChicken(Shot s) {
		s.body.setDeltaMovement(s.speed);
		boolean wall = s.ticks > 2 && (s.body.horizontalCollision || s.body.verticalCollision);
		Racer target = near(s.body.position(), s.owner, 1.7);
		if (target != null && reflect(s, target)) return false;
		if (!wall && target == null && s.ticks <= 45) return false;
		Vec3 at = s.body.position();
		if (target != null) {
			game.progress(s.owner, Task.CHICKEN);
			if (s.magic) surprise(s.owner, target);
		}
		blast(at, s.owner, 3.2, 3, 0.8);
		return true;
	}

	/** Возвращает true, когда снаряд закончил полёт. */
	private boolean fly(Shot s) {
		Vec3 at = s.body.position();
		if (s.kind == Kind.BOOMERANG && s.ticks > 14) {
			ServerPlayer owner = game.player(s.owner);
			if (s.ticks == 15) s.hit.clear();
			if (owner == null || s.ticks > 80) return true;
			Vec3 home = owner.position().add(0, 1, 0).subtract(at);
			if (home.length() < 1.3) return true;
			s.speed = home.normalize().scale(1.0);
		} else if (s.kind != Kind.BOOMERANG) {
			s.speed = s.speed.add(0, s.kind == Kind.ARROW ? -0.02 : -0.06, 0);
		}
		// Проверяем путь мелкими шагами, чтобы быстрая стрела не пролетела сквозь игрока или стену.
		int steps = Math.max(1, (int) Math.ceil(s.speed.length() / 0.4));
		for (int i = 0; i < steps; i++) {
			Vec3 next = at.add(s.speed.scale(1.0 / steps));
			Racer target = near(next, s.owner, 1.1);
			if (target != null && !s.hit.contains(target)) {
				if (reflect(s, target)) return false;
				s.hit.add(target);
				if (land(s, next, target)) return true;
			}
			if (solid(next) && !(s.kind == Kind.BOOMERANG && s.ticks > 14)) {
				if (s.kind == Kind.BOOMERANG) {
					s.ticks = 14;
					break;
				}
				if (s.kind != Kind.GRENADE || ++s.bounces > 3) {
					land(s, at, null);
					return true;
				}
				boolean sideX = solid(new Vec3(next.x, at.y, at.z));
				boolean sideZ = solid(new Vec3(at.x, at.y, next.z));
				s.speed = new Vec3(sideX ? -s.speed.x * 0.7 : s.speed.x * 0.8, sideX || sideZ ? s.speed.y : Math.abs(s.speed.y) * 0.75 + 0.1,
						sideZ ? -s.speed.z * 0.7 : s.speed.z * 0.8);
				game.soundAt(at, "block.slime_block.hit", 1.4);
				break;
			}
			at = next;
		}
		s.body.setPos(at.x, at.y, at.z);
		if (s.kind == Kind.GRENADE && s.ticks > 70) {
			land(s, at, null);
			return true;
		}
		return s.ticks > 100 || at.y < Track.Y - 6;
	}

	private boolean solid(Vec3 at) {
		BlockState state = game.level().getBlockState(BlockPos.containing(at.x, at.y, at.z));
		return !state.isAir() && state.getFluidState().isEmpty();
	}

	private boolean reflect(Shot s, Racer target) {
		if (target.mirrorUntil < game.now()) return false;
		s.owner = target;
		s.speed = s.speed.scale(-1);
		s.ticks = Math.min(s.ticks, 1);
		s.hit.clear();
		game.cmd.bar(target.name, "Отражено!");
		game.cmd.sound(target.name, "item.shield.block", 1.3);
		return true;
	}

	/** Попадание. Возвращает true, если снаряд исчезает. */
	private boolean land(Shot s, Vec3 at, Racer target) {
		boolean battle = game.phase() == Game.Phase.BATTLE;
		ServerPlayer shooter = game.player(s.owner);
		switch (s.kind) {
			case ARROW -> {
				if (target != null) {
					if (shooter != null) game.hurt(game.player(target), shooter, battle ? 4 : 2);
					surprise(s.owner, target);
				}
				return true;
			}
			case BOOMERANG -> {
				if (target != null && shooter != null) {
					game.hurt(game.player(target), shooter, battle ? 5 : 2);
					game.cmd.sound(target.name, "entity.player.attack.strong", 1.3);
				}
				return false;
			}
			case JAR -> {
				boolean storm = target != null && target.cloudUntil > game.now();
				strike(at, s.owner, battle ? 5 : 3);
				if (storm) {
					// Сочетание: туча и молния дают грозу.
					game.cmd.title(target.name, "yellow", "Гроза!", "Туча бьёт током");
					game.cmd.effect(target.name, "slowness", 3, 4);
					for (int i = 1; i <= 3; i++)
						game.later(i * 12, () -> { if (game.player(target) != null && target.alive) strike(game.player(target).position(), s.owner, 2); });
				}
				return true;
			}
			default -> {
				blast(at, s.owner, 3.5, battle ? 7 : 3, 1.0);
				return true;
			}
		}
	}

	/** Случайный эффект лука-сюрприза. */
	private void surprise(Racer from, Racer target) {
		String name = target.name;
		String text = switch (random.nextInt(8)) {
			case 0 -> effect(name, "poison", 4, 0, "яд");
			case 1 -> effect(name, "levitation", 2, 1, "полёт");
			case 2 -> effect(name, "slowness", 4, 2, "замедление");
			case 3 -> effect(name, "weakness", 6, 0, "слабость");
			case 4 -> effect(name, "nausea", 6, 0, "головокружение");
			case 5 -> effect(name, "glowing", 10, 0, "свечение");
			case 6 -> effect(name, "regeneration", 4, 1, "лечение, не повезло");
			default -> {
				game.swap(from, target);
				yield "обмен местами";
			}
		};
		game.cmd.bar(from.name, "Сюрприз: " + text);
		game.cmd.bar(name, "Сюрприз: " + text);
	}

	private String effect(String name, String effect, int seconds, int level, String text) {
		game.cmd.effect(name, effect, seconds, level);
		return text;
	}

	/** Взрыв без разрушения блоков. Если стрелявшего нет, урон получают все. */
	void blast(Vec3 at, Racer owner, double radius, float damage, double force) {
		game.cmd.run("execute in minecraft:overworld run particle minecraft:explosion %.2f %.2f %.2f 0.4 0.4 0.4 0 4", at.x, at.y, at.z);
		game.soundAt(at, "entity.generic.explode", 1.4);
		hitAround(at, owner, radius, damage, force);
	}

	/** Молния только для вида: огня нет, урон считаем сами. */
	void strike(Vec3 at, Racer owner, float damage) {
		LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(game.level(), EntitySpawnReason.COMMAND);
		if (bolt != null) {
			bolt.setPos(at.x, at.y, at.z);
			bolt.setVisualOnly(true);
			game.level().addFreshEntity(bolt);
		}
		hitAround(at, owner, 2.8, damage, 0.4);
	}

	private void hitAround(Vec3 at, Racer owner, double radius, float damage, double force) {
		if (game.phase() != Game.Phase.RACE && game.phase() != Game.Phase.BATTLE) return;
		ServerPlayer from = owner == null ? null : game.player(owner);
		for (Racer other : List.copyOf(game.racers())) {
			ServerPlayer o = game.player(other);
			if (other == owner || !other.alive || o == null || other.place > 0 && game.phase() == Game.Phase.RACE) continue;
			Vec3 away = o.position().add(0, 0.9, 0).subtract(at);
			if (away.length() > radius) continue;
			// В гонке чужие взрывы только толкают и слегка ранят.
			game.hurt(o, from, game.phase() == Game.Phase.RACE ? Math.min(damage, 3) : damage);
			Vec3 flat = new Vec3(away.x, 0, away.z);
			Vec3 dir = flat.length() < 0.01 ? Vec3.ZERO : flat.normalize().scale(force);
			game.push(o, new Vec3(dir.x, 0.5, dir.z));
		}
	}

	void clear() {
		for (Shot s : shots) s.body.discard();
		for (Banana b : bananas) if (b.body() != null) b.body().discard();
		for (Entity e : decoys) e.discard();
		shots.clear();
		bananas.clear();
		decoys.clear();
	}
}
