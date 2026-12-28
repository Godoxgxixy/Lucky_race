package dev.diyor.tower;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Прохождение одной башни: вся команда в кооперативе или один игрок в гонке. */
final class Run {
	enum Stage { ROOM, CARDS, WON, LOST }

	private static final class Plate {
		final Entity body;
		final Vec3 at;
		final double radius;
		final int when;
		final float damage;
		final boolean lightning;

		Plate(Entity body, Vec3 at, double radius, int when, float damage, boolean lightning) {
			this.body = body;
			this.at = at;
			this.radius = radius;
			this.when = when;
			this.damage = damage;
			this.lightning = lightning;
		}
	}

	/** Пол, стены, украшение. */
	private static final String[][] STYLE = {
		{"stone_bricks", "cobblestone", "chiseled_stone_bricks"}, {"polished_andesite", "stone_bricks", "polished_diorite"},
		{"deepslate_tiles", "deepslate_bricks", "chiseled_deepslate"}, {"prismarine_bricks", "dark_prismarine", "sea_lantern"},
		{"iron_block", "polished_deepslate", "gilded_blackstone"}, {"red_nether_bricks", "nether_bricks", "magma_block"},
		{"purpur_block", "purpur_pillar", "end_stone_bricks"}, {"quartz_bricks", "smooth_quartz", "gold_block"},
		{"polished_blackstone_bricks", "blackstone", "crying_obsidian"}, {"obsidian", "polished_blackstone", "crying_obsidian"}};

	final Game game;
	final int index;
	final Tower tower;
	final List<Hero> heroes = new ArrayList<>();
	final long seed;
	private final List<RoomType> plan;
	private final List<LivingEntity> mobs = new ArrayList<>();
	private final List<Entity> props = new ArrayList<>();
	private final List<Plate> plates = new ArrayList<>();
	int floor = -1;
	Stage stage = Stage.CARDS;
	Room room;
	Curse curse;
	int floorStart;
	int cardsUntil;
	int finishedAt;
	int doneFloors;

	Run(Game game, int index, Tower tower, long seed) {
		this.game = game;
		this.index = index;
		this.tower = tower;
		this.seed = seed;
		this.plan = plan(new Random(seed));
	}

	/** Четыре боевые комнаты и четыре задачи вперемешку, боссы на 5 и 10 этажах. */
	private static List<RoomType> plan(Random random) {
		List<RoomType> fights = new ArrayList<>();
		List<RoomType> puzzles = new ArrayList<>();
		for (RoomType t : RoomType.values()) if (!t.boss) (t.combat ? fights : puzzles).add(t);
		Collections.shuffle(fights, random);
		Collections.shuffle(puzzles, random);
		List<RoomType> plan = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			boolean fightFirst = i == 0 || random.nextBoolean();
			plan.add(fightFirst ? fights.get(i) : puzzles.get(i));
			plan.add(fightFirst ? puzzles.get(i) : fights.get(i));
		}
		plan.add(4, RoomType.GUARDIAN);
		plan.add(RoomType.HOST);
		return plan;
	}

	List<RoomType> plan() { return plan; }

	// ---------- Координаты и блоки ----------

	int cx() { return tower.centerX(index); }
	int cz() { return tower.z; }
	int fy() { return Tower.BASE + Math.max(0, floor) * Tower.HEIGHT; }

	Vec3 at(double x, double y, double z) {
		return new Vec3(cx() + 0.5 + x, fy() + y, cz() + 0.5 + z);
	}

	BlockPos pos(int x, int y, int z) {
		return new BlockPos(cx() + x, fy() + y, cz() + z);
	}

	void set(int x, int y, int z, String name) {
		tower.level.setBlock(pos(x, y, z), Tower.state(name), Tower.QUIET);
	}

	BlockState get(int x, int y, int z) {
		return tower.level.getBlockState(pos(x, y, z));
	}

	void fill(int x1, int y1, int z1, int x2, int y2, int z2, String name) {
		for (int y = y1; y <= y2; y++) for (int x = x1; x <= x2; x++) for (int z = z1; z <= z2; z++) set(x, y, z, name);
	}

	/** Координаты игрока внутри комнаты. */
	Vec3 local(ServerPlayer p) {
		return p.position().subtract(at(0, 0, 0));
	}

	String[] style() { return STYLE[floor % STYLE.length]; }

	private void shell() {
		String[] s = style();
		// Сначала жидкости прошлой попытки, потом остальное.
		for (int pass = 0; pass < 2; pass++)
			for (int y = 1; y < Tower.HEIGHT; y++) for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
				BlockState b = get(x, y, z);
				if (!b.isAir() && (pass == 1 || !b.getFluidState().isEmpty())) set(x, y, z, "air");
			}
		for (int x = -11; x <= 11; x++) for (int z = -11; z <= 11; z++) {
			boolean edge = Math.abs(x) == 11 || Math.abs(z) == 11;
			boolean corner = Math.abs(x) == 11 && Math.abs(z) == 11;
			set(x, 0, z, edge ? s[1] : s[0]);
			boolean lamp = !edge && x % 4 == 0 && z % 4 == 0;
			set(x, Tower.HEIGHT, z, lamp ? "ochre_froglight" : s[1]);
			if (edge) for (int y = 1; y < Tower.HEIGHT; y++) {
				boolean window = !corner && y >= 5 && y <= 7 && (Math.abs(x) == 11 ? Math.abs(z) % 6 == 0 : Math.abs(x) % 6 == 0);
				set(x, y, z, corner ? s[2] : window ? "tinted_glass" : y % 6 == 3 && !corner && (x + z) % 5 == 0 ? "ochre_froglight" : s[1]);
			}
		}
	}

	// ---------- Этажи ----------

	void enter(int next) {
		cleanFloor();
		floor = next;
		stage = Stage.ROOM;
		shell();
		RoomType type = plan.get(floor);
		Random random = new Random(seed * 31 + floor);
		curse = null;
		if (floor >= game.difficulty.cursesFrom() && !type.boss) {
			List<Curse> options = new ArrayList<>(Arrays.asList(Curse.values()));
			options.removeIf(c -> c.combat && !type.combat);
			curse = options.get(random.nextInt(options.size()));
		}
		room = type.create(this, random);
		room.build();
		floorStart = game.now();
		for (Hero h : heroes) {
			h.state = Hero.State.PLAY;
			place(h);
			game.floorModifiers(h, curse);
			game.cmd.title(h.name, type.boss ? "red" : "gold", (floor + 1) + ". " + room.title(), room.goal());
			if (curse != null) game.cmd.tell(h.name, "dark_red", "Проклятие этажа: " + curse.title + ". " + curse.text);
			game.cmd.sound(h.name, type.boss ? "entity.wither.spawn" : "block.beacon.activate", 1);
		}
	}

	void place(Hero h) {
		Vec3 e = room.entry();
		int i = heroes.indexOf(h);
		game.cmd.run("gamemode adventure %s", h.name);
		game.cmd.tp(h.name, e.x + (heroes.size() > 1 ? (i % 2 == 0 ? -0.7 : 0.7) : 0), e.y, e.z, 0, 0);
		ServerPlayer p = game.player(h);
		if (p != null) {
			game.push(p, Vec3.ZERO);
			p.clearFire();
		}
		h.safeUntil = game.now() + 40;
	}

	/** Упал или попал в ловушку, из которой нет выхода: урон и возврат ко входу. */
	void fell(Hero h, float damage) {
		if (!h.playing()) return;
		game.hurt(h, damage);
		if (!h.playing() || stage != Stage.ROOM) return;
		int safe = h.safeUntil;
		place(h);
		h.safeUntil = Math.max(safe, game.now() + 20);
	}

	void cleanFloor() {
		for (LivingEntity m : List.copyOf(mobs)) m.discard();
		for (Entity e : props) e.discard();
		for (Plate p : plates) if (p.body != null) p.body.discard();
		mobs.clear();
		props.clear();
		plates.clear();
		game.cmd.run("bossbar remove trialtower:boss_%d", index);
	}

	List<Hero> playing() {
		List<Hero> list = new ArrayList<>();
		for (Hero h : heroes) if (h.playing() && game.player(h) != null) list.add(h);
		return list;
	}

	Hero anyone(Random random) {
		List<Hero> list = playing();
		return list.isEmpty() ? null : list.get(random.nextInt(list.size()));
	}

	void tick() {
		if (stage == Stage.ROOM) {
			for (Hero h : List.copyOf(heroes)) game.tickHero(this, h);
			if (stage != Stage.ROOM) return;
			tickPlates();
			tickMobs();
			if (curse != null) tickCurse();
			if (playing().isEmpty()) return;
			room.t++;
			room.tick();
			if (room.done && stage == Stage.ROOM) game.floorDone(this);
		} else if (stage == Stage.CARDS) {
			boolean waiting = false;
			for (Hero h : heroes) if (!h.cards.isEmpty()) waiting = true;
			if (waiting && game.now() >= cardsUntil) for (Hero h : heroes) if (!h.cards.isEmpty()) game.pick(h, 0);
			if (!waiting) enter(floor + 1);
		}
	}

	private void tickCurse() {
		switch (curse) {
			case STORM -> {
				Hero h = room.t % 90 == 60 ? anyone(room.random) : null;
				if (h != null) plate(game.player(h).position(), 1.6, 30, 5, true);
			}
			case FOG -> {
				if (room.t % 300 == 100) for (Hero h : playing()) game.cmd.effect(h.name, "darkness", 6, 0);
			}
			default -> {}
		}
	}

	// ---------- Мобы ----------

	/** Создаёт врага с учётом сложности, числа игроков и проклятия. */
	LivingEntity mob(String type, Vec3 at, double health, double damage, double speed, String extra) {
		double hp = health * game.difficulty.health * (1 + 0.045 * floor) * (curse == Curse.TOUGH ? 1.4 : 1);
		double hit = damage * game.difficulty.damage;
		double run = speed * (curse == Curse.FAST ? 1.25 : 1);
		String nbt = String.format(java.util.Locale.ROOT, "Health:%.1ff,PersistenceRequired:1b,CanPickUpLoot:0b,DeathLootTable:\"minecraft:empty\","
				+ "attributes:[{id:\"minecraft:max_health\",base:%.1fd},{id:\"minecraft:attack_damage\",base:%.1fd},"
				+ "{id:\"minecraft:movement_speed\",base:%.3fd},{id:\"minecraft:follow_range\",base:40.0d},{id:\"minecraft:spawn_reinforcements\",base:0.0d}",
				hp, hp, hit, run);
		if (!extra.startsWith("{id:")) nbt += "]" + (extra.isEmpty() ? "" : "," + extra);
		else nbt += "," + extra;
		Entity e = game.spawn(type, at, nbt);
		if (!(e instanceof LivingEntity living)) return null;
		mobs.add(living);
		return living;
	}

	/** Обычный враг, подходящий по этажу. Урон оружия в руках прибавляется к указанному. */
	LivingEntity wave(Random random, Vec3 at) {
		int tier = floor / 3;
		return switch (random.nextInt(tier == 0 ? 4 : tier == 1 ? 6 : 7)) {
			case 0 -> mob("zombie", at, 18, 3.5, 0.25, "equipment:{head:{id:\"minecraft:leather_helmet\",count:1}}");
			case 1 -> mob("skeleton", at, 15, 3, 0.25, "equipment:{mainhand:{id:\"minecraft:bow\",count:1}}");
			case 2 -> mob("spider", at, 14, 3, 0.32, "");
			case 3 -> mob("husk", at, 20, 4, 0.24, "");
			case 4 -> mob("stray", at, 17, 3, 0.26, "equipment:{mainhand:{id:\"minecraft:bow\",count:1}}");
			case 5 -> mob("vindicator", at, 20, 1, 0.33, "equipment:{mainhand:{id:\"minecraft:iron_axe\",count:1}}");
			default -> mob("wither_skeleton", at, 24, 2, 0.27, "equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}}");
		};
	}

	List<LivingEntity> mobs() { return mobs; }

	private void tickMobs() {
		mobs.removeIf(m -> m.isRemoved() || !m.isAlive());
		if (room.t % 20 != 0) return;
		for (LivingEntity m : mobs) {
			double dx = m.getX() - cx() - 0.5, dy = m.getY() - fy(), dz = m.getZ() - cz() - 0.5;
			if (Math.abs(dx) > 11 || Math.abs(dz) > 11 || dy < 0 || dy > Tower.HEIGHT) {
				Vec3 c = at(0, 1, 0);
				m.teleportTo(c.x, c.y, c.z);
			}
			if (m instanceof Mob mob && (mob.getTarget() == null || !mob.getTarget().isAlive() || !isTarget(mob.getTarget()))) {
				Hero nearest = nearest(m.position());
				mob.setTarget(nearest == null ? null : game.player(nearest));
			}
		}
	}

	private boolean isTarget(LivingEntity e) {
		for (Hero h : heroes) if (h.id.equals(e.getUUID())) return h.playing();
		return false;
	}

	Hero nearest(Vec3 from) {
		Hero best = null;
		double min = 1000;
		for (Hero h : playing()) {
			double d = game.player(h).position().distanceTo(from);
			if (d < min) {
				min = d;
				best = h;
			}
		}
		return best;
	}

	void mobDied(LivingEntity mob) {
		if (curse == Curse.VOLATILE && stage == Stage.ROOM) plate(mob.position(), 2, 22, 4, false);
	}

	// ---------- Предметы обстановки и красные метки ----------

	Entity prop(Entity e) {
		if (e != null) props.add(e);
		return e;
	}

	Entity box(Vec3 at, String block, double x, double y, double z, double sx, double sy, double sz) {
		return prop(game.spawn("block_display", at, String.format(java.util.Locale.ROOT,
				"block_state:\"minecraft:%s\",teleport_duration:1,brightness:{sky:15,block:15},transformation:{left_rotation:[0f,0f,0f,1f],"
				+ "right_rotation:[0f,0f,0f,1f],translation:[%.3ff,%.3ff,%.3ff],scale:[%.3ff,%.3ff,%.3ff]}", block, x, y, z, sx, sy, sz)));
	}

	Entity text(Vec3 at, String text, String color) {
		return prop(game.spawn("text_display", at, "billboard:\"center\",line_width:160,text:{text:" + Cmd.quote(text) + ",color:\"" + color + "\"}"));
	}

	/** Предупреждение на полу, а через delay тиков удар по квадрату. */
	void plate(Vec3 at, double radius, int delay, float damage, boolean lightning) {
		Entity body = game.spawn("block_display", at.add(0, 0.03, 0), String.format(java.util.Locale.ROOT,
				"block_state:\"minecraft:red_stained_glass\",brightness:{sky:15,block:15},transformation:{left_rotation:[0f,0f,0f,1f],"
				+ "right_rotation:[0f,0f,0f,1f],translation:[%.3ff,0f,%.3ff],scale:[%.3ff,0.06f,%.3ff]}", -radius, -radius, radius * 2, radius * 2));
		plates.add(new Plate(body, at, radius, game.now() + delay, damage, lightning));
	}

	private void tickPlates() {
		for (Plate p : List.copyOf(plates)) {
			if (game.now() < p.when) continue;
			plates.remove(p);
			if (p.body != null) p.body.discard();
			if (p.lightning) game.bolt(p.at);
			else game.boom(p.at);
			for (Hero h : playing()) {
				Vec3 d = game.player(h).position().subtract(p.at);
				if (Math.abs(d.x) <= p.radius + 0.25 && Math.abs(d.z) <= p.radius + 0.25 && d.y > -1.5 && d.y < 3) game.hurt(h, p.damage);
			}
		}
	}

	/** Место без красных меток подальше от врага: так играет внимательный бот. */
	Vec3 safeSpot(Random random, Vec3 enemy) {
		Vec3 best = at(0, 1, -8);
		for (int i = 0; i < 40; i++) {
			Vec3 v = at(random.nextInt(17) - 8, 1, random.nextInt(17) - 8);
			if (!tower.level.getBlockState(BlockPos.containing(v.x, v.y, v.z)).isAir()) continue;
			boolean safe = v.distanceTo(enemy) > 5;
			for (Plate p : plates) if (Math.abs(v.x - p.at.x) < p.radius + 0.4 && Math.abs(v.z - p.at.z) < p.radius + 0.4) safe = false;
			if (safe) return v;
		}
		return best;
	}

	String time() {
		return Game.time((stage == Stage.WON || stage == Stage.LOST ? finishedAt : game.now()) - game.startedAt());
	}
}
