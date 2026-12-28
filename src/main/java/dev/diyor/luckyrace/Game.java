package dev.diyor.luckyrace;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Ход игры: лобби, отсчёт, гонка, битва, финал. */
final class Game {
	enum Phase { IDLE, COUNTDOWN, RACE, PREPARE, BATTLE, END }

	static final int MAX_PLAYERS = 4;
	private static final int RACE_LIMIT = 20 * 60 * 8;
	private static final int AFTER_FIRST = 20 * 60;
	private static final int EVENT_EVERY = 20 * 50;

	private record Later(int at, Runnable action) {}
	private record Temp(BlockPos pos, String placed, BlockState before, int until) {}

	private final Random random = new Random();
	private final Set<UUID> lobby = new LinkedHashSet<>();
	private final Map<UUID, Racer> racers = new LinkedHashMap<>();
	private final List<Later> tasks = new ArrayList<>();
	private final List<Temp> temps = new ArrayList<>();
	/** Всё, что появилось на трассе: предметы, мобы, снаряды. После игры исчезает. */
	private final List<Entity> spawned = new ArrayList<>();

	private MinecraftServer server;
	private Saves saves;
	private Phase phase = Phase.IDLE;
	private Track track;
	private int now;
	private int phaseAt;
	private int raceEnd;
	private int finished;
	private int doubleLootUntil;
	private Arena arena;
	private boolean solo;
	private boolean ownDamage;

	Cmd cmd;
	final Pranks pranks = new Pranks(this, random);
	final Loot loot = new Loot(this, random);
	final Powers powers = new Powers(this, random);

	Phase phase() { return phase; }
	int now() { return now; }
	ServerLevel level() { return track.level; }
	Collection<Racer> racers() { return racers.values(); }

	ServerPlayer player(Racer r) {
		return server.getPlayerList().getPlayer(r.id);
	}

	private Racer racer(Player p) {
		return racers.get(p.getUUID());
	}

	// ---------- Сервер ----------

	void serverStarted(MinecraftServer started) {
		server = started;
		cmd = new Cmd(started);
		saves = new Saves(started);
		int[] old = saves.loadArena();
		if (old != null) {
			new Track(started.overworld(), old[0], old[1], old[2]).clear();
			saves.deleteArena();
		}
	}

	void entityAppeared(Entity entity) {
		if (track != null && !(entity instanceof Player) && entity.level() == track.level && entity.getY() > Track.Y - 30
				&& entity.getX() > track.minX() - 40 && entity.getX() < track.maxX() + 40
				&& entity.getZ() > track.minZ() - 40 && entity.getZ() < track.maxZ() + 40) spawned.add(entity);
	}

	void serverStopping() {
		if (phase != Phase.IDLE) finish();
		lobby.clear();
	}

	void playerJoined(ServerPlayer p) {
		if (racer(p) == null && saves.has(p)) saves.restore(p, cmd);
	}

	/** Вещи вышедшего игрока ждут его в файле и вернутся при входе. */
	void playerLeft(ServerPlayer p) {
		lobby.remove(p.getUUID());
		Racer r = racers.remove(p.getUUID());
		if (r != null) say("gray", r.name + " вышел из гонки");
	}

	// ---------- Команды ----------

	void join(ServerPlayer p) {
		String name = p.getScoreboardName();
		if (phase != Phase.IDLE) cmd.tell(name, "red", "Игра уже идёт, дождись конца.");
		else if (lobby.size() >= MAX_PLAYERS && !lobby.contains(p.getUUID())) cmd.tell(name, "red", "Уже набралось 4 игрока.");
		else if (lobby.add(p.getUUID()))
			cmd.run("tellraw @a {\"text\":%s,\"color\":\"gold\"}",
					Cmd.quote(name + " участвует в лаки-гонке (" + lobby.size() + "/4). Вступить: /lucky join, начать: /lucky start, правила: /lucky help"));
		else cmd.tell(name, "yellow", "Ты уже в списке.");
	}

	void leave(ServerPlayer p) {
		String name = p.getScoreboardName();
		if (lobby.remove(p.getUUID())) {
			cmd.tell(name, "yellow", "Ты вышел из списка.");
		} else if (racer(p) != null) {
			racers.remove(p.getUUID());
			saves.restore(p, cmd);
			say("gray", name + " вышел из гонки");
		} else {
			cmd.tell(name, "yellow", "Ты не участвуешь в игре.");
		}
	}

	void stop(ServerPlayer p) {
		if (phase == Phase.IDLE) cmd.tell(p.getScoreboardName(), "yellow", "Игра не идёт.");
		else if (racer(p) == null) cmd.tell(p.getScoreboardName(), "red", "Остановить игру может только участник.");
		else {
			say("yellow", p.getScoreboardName() + " остановил игру");
			finish();
		}
	}

	void help(ServerPlayer p) {
		for (String line : new String[] {
			"Лаки-гонка: ломай блоки удачи в стенах, беги к финишу, потом битва.",
			"Фиолетовый: что угодно. Красный: оружие и риск. Синий: предметы для гонки.",
			"Чёрный: сокровище или двойная пакость. Радужный: действует на всех.",
			"На развилке: слева прыжки и чёрные блоки, справа медленно, но спокойно.",
			"Сочетания (второй предмет в левой руке): крюк + молот, куриная пушка + лук-сюрприз.",
			"Ещё сочетания: туча, потом молния; банан, потом ледяной посох.",
			"Команды: /lucky join, start, leave, stop"})
			cmd.tell(p.getScoreboardName(), "yellow", line);
	}

	void start(ServerPlayer starter) {
		String name = starter.getScoreboardName();
		if (phase != Phase.IDLE) {
			cmd.tell(name, "red", "Игра уже идёт.");
			return;
		}
		if (!lobby.contains(starter.getUUID())) {
			cmd.tell(name, "red", "Сначала вступи: /lucky join");
			return;
		}
		List<ServerPlayer> players = new ArrayList<>();
		for (UUID id : lobby) {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p == null) continue;
			if (!p.isAlive()) {
				cmd.tell(name, "red", p.getScoreboardName() + " сейчас мёртв, подождите возрождения.");
				return;
			}
			if (saves.has(p)) {
				cmd.tell(name, "red", "У " + p.getScoreboardName() + " остались невозвращённые вещи. Ему нужно перезайти.");
				return;
			}
			players.add(p);
		}
		int bx = starter.blockPosition().getX();
		int bz = starter.blockPosition().getZ();
		Track planned = new Track(server.overworld(), bx, bz, players.size());
		if (!planned.isFree()) {
			cmd.tell(name, "red", "В небе над этим местом есть постройки. Отойди подальше и попробуй снова.");
			return;
		}
		try {
			for (ServerPlayer p : players) {
				p.closeContainer();
				saves.save(p);
			}
			saves.saveArena(bx, bz, players.size());
		} catch (Exception e) {
			LuckyRace.LOG.error("Cannot save players, race cancelled", e);
			for (ServerPlayer p : players) saves.restore(p, cmd);
			cmd.tell(name, "red", "Не удалось сохранить вещи, игра отменена.");
			return;
		}

		track = planned;
		track.build(random);
		finished = 0;
		doubleLootUntil = 0;
		arena = null;
		solo = players.size() == 1;
		int lane = 0;
		for (ServerPlayer p : players) {
			Racer r = new Racer(p.getUUID(), p.getScoreboardName(), lane++);
			racers.put(r.id, r);
			p.getInventory().clearContent();
			p.clearFire();
			Saves.clearBuffs(r.name, cmd);
			cmd.run("gamemode survival %s", r.name);
			cmd.run("attribute %s minecraft:safe_fall_distance modifier add luckyrace:fall 200 add_value", r.name);
			p.setHealth(p.getMaxHealth());
			cmd.effect(r.name, "saturation", 1, 9);
			checkpoint(r);
		}
		lobby.clear();
		enter(Phase.COUNTDOWN);
		if (solo) say("yellow", "Пробный режим: ты один, соперников в битве не будет.");
	}

	private void enter(Phase next) {
		phase = next;
		phaseAt = now + 1;
		for (Racer r : racers.values()) r.history.clear();
	}

	// ---------- Тик ----------

	void tick() {
		if (phase == Phase.IDLE) return;
		now++;
		if (racers.isEmpty()) {
			finish();
			return;
		}
		runTasks();
		if (phase == Phase.IDLE) return;
		int t = now - phaseAt;
		switch (phase) {
			case COUNTDOWN -> countdown(t);
			case RACE -> race();
			case PREPARE -> prepare(t);
			case BATTLE -> battle(t);
			case END -> {
				if (t % 15 == 0 && t < 100) firework();
				if (t > 160) finish();
			}
			default -> {}
		}
		if (phase == Phase.IDLE) return;
		powers.tick();
		if (now % 5 == 0) killBelow();
	}

	private void runTasks() {
		List<Later> due = new ArrayList<>();
		for (Iterator<Later> it = tasks.iterator(); it.hasNext();) {
			Later l = it.next();
			if (l.at() <= now) {
				due.add(l);
				it.remove();
			}
		}
		for (Later l : due) l.action().run();
		temps.removeIf(b -> {
			if (b.until() > now) return false;
			// Если блок уже изменился (например, пол арены исчез), не трогаем его.
			if (level().getBlockState(b.pos()).getBlock() == Track.state(b.placed()).getBlock()) level().setBlock(b.pos(), b.before(), Track.QUIET);
			return true;
		});
	}

	private void countdown(int t) {
		if (t % 20 == 0) {
			int left = 5 - t / 20;
			if (left > 0) {
				for (Racer r : racers.values()) {
					cmd.title(r.name, "yellow", String.valueOf(left), "Ломай блоки удачи и беги к финишу!");
					cmd.sound(r.name, "block.note_block.hat", 1);
				}
			} else {
				track.gate(false);
				enter(Phase.RACE);
				raceEnd = now + RACE_LIMIT;
				for (Racer r : racers.values()) {
					cmd.title(r.name, "green", "Вперёд!", "");
					cmd.sound(r.name, "entity.ender_dragon.growl", 1.5);
					giveTask(r);
				}
				return;
			}
		}
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (p != null && p.getY() < Track.Y - 1) checkpoint(r);
		}
	}

	private void race() {
		boolean allDone = true;
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (p == null) continue;
			remember(r, p);
			if (p.getY() < Track.Y - 4) {
				if (powers.popBubble(r, p) && r.ground != null) {
					cmd.tp(r.name, r.ground.x, r.ground.y, r.ground.z, p.getYRot(), p.getXRot());
					push(p, Vec3.ZERO);
				} else {
					fell(r);
				}
				continue;
			}
			if (r.place > 0) continue;
			allDone = false;
			if (p.onGround()) {
				BlockState under = level().getBlockState(p.blockPosition().below());
				if (!under.isAir() && under.getFluidState().isEmpty()) r.ground = p.position();
				if (now > r.boostAt && under.getBlock() == Track.state(Track.BOOST).getBlock()) {
					r.boostAt = now + 15;
					push(p, new Vec3(0, 0.45, 0.95));
					cmd.sound(r.name, "block.note_block.chime", 1.5);
				}
			}
			boolean inLane = Math.abs(p.getX() - (track.laneX(r.lane) + 0.5)) < 4.5;
			if (r.passed < Track.WALLS && p.getZ() > track.wallZ(r.passed) + 1.0) {
				if (!track.cleared(r.lane, r.passed)) {
					cmd.bar(r.name, "Сначала сломай блоки удачи в стене!");
					checkpoint(r);
				} else if (inLane && p.onGround()) {
					r.side = p.getX() < track.laneX(r.lane) + 0.5 ? -2 : 2;
					r.passed++;
					cmd.sound(r.name, "block.note_block.pling", 0.8 + r.passed * 0.06);
				}
			} else if (r.passed == Track.WALLS && p.getZ() > track.z + Track.FINISH && p.onGround()) {
				reachFinish(r);
			}
		}
		if (phase != Phase.RACE) return;
		int t = now - phaseAt;
		if (t > 0 && t % EVENT_EVERY == 0 && !allDone) event(random.nextInt(6));
		if (now % 10 == 0) raceBar();
		if (allDone || now >= raceEnd) prepareBattle();
	}

	private void fell(Racer r) {
		r.falls++;
		checkpoint(r);
	}

	private void reachFinish(Racer r) {
		if (r.task == Task.CAREFUL && r.falls <= 1 && !r.taskDone) completeTask(r);
		r.place = ++finished;
		say("gold", r.name + " финишировал, место: " + r.place);
		if (r.place == 1) {
			loot.weapon(r);
			loot.supply(r);
			cmd.run("attribute %s minecraft:max_health modifier add luckyrace:winner 6 add_value", r.name);
			cmd.title(r.name, "gold", "Первый!", "+3 сердца, оружие и припасы");
			raceEnd = Math.min(raceEnd, now + AFTER_FIRST);
			if (racers.size() > 1) say("yellow", "До битвы осталось не больше минуты!");
		} else {
			cmd.title(r.name, "green", "Финиш!", "Жди битву");
		}
	}

	private void raceBar() {
		List<Racer> order = new ArrayList<>(racers.values());
		order.sort(Comparator.comparingInt((Racer r) -> r.place > 0 ? r.place : 100 - r.passed));
		for (Racer r : racers.values()) {
			String text = "Стены " + r.passed + "/" + Track.WALLS + "  |  Место " + (order.indexOf(r) + 1) + "/" + racers.size();
			if (finished > 0) text += "  |  Битва через " + Math.max(0, (raceEnd - now) / 20) + " с";
			if (now < doubleLootUntil) text += "  |  Двойная добыча!";
			if (r.place == 0 || finished > 0) cmd.bar(r.name, text);
		}
	}

	private void prepareBattle() {
		Arena.Kind[] kinds = Arena.Kind.values();
		prepareBattle(kinds[random.nextInt(kinds.length)]);
	}

	void prepareBattle(Arena.Kind kind) {
		enter(Phase.PREPARE);
		powers.clear();
		arena = new Arena(this, track, kind, random);
		arena.build();
		say("gold", "Арена: " + kind.title + ". " + kind.hint);
		int i = 0;
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (p == null) continue;
			loot.balance(r);
			r.slamAt = -1;
			r.magnet = false;
			if (r.task != null) say(r.taskDone ? "light_purple" : "gray",
					r.name + (r.taskDone ? " выполнил" : " не выполнил") + " тайное задание: " + r.task.text);
			if (r.taskDone) {
				cmd.run("attribute %s minecraft:max_health modifier add luckyrace:task 4 add_value", r.name);
				loot.trick(r);
				loot.supply(r);
			}
			Vec3 at = arena.spawn(i++, racers.size());
			Vec3 look = arena.center().subtract(at);
			cmd.run("effect clear %s", r.name);
			cmd.run("attribute %s minecraft:gravity modifier remove luckyrace:moon", r.name);
			cmd.tp(r.name, at.x, at.y, at.z, (float) Math.toDegrees(Math.atan2(-look.x, look.z)), 0);
			push(p, Vec3.ZERO);
			p.clearFire();
			p.setHealth(p.getMaxHealth());
			cmd.effect(r.name, "saturation", 1, 9);
		}
	}

	private void prepare(int t) {
		if (t % 20 == 0) {
			int left = 10 - t / 20;
			for (Racer r : racers.values()) {
				if (left > 0) cmd.title(r.name, "red", String.valueOf(left), "Надень броню и возьми оружие!");
				else cmd.title(r.name, "dark_red", "Бой!", arena.kind.hint);
			}
			if (left <= 0) {
				enter(Phase.BATTLE);
				return;
			}
		}
		// До начала боя никто не должен упасть.
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (p != null && p.getY() < Track.Y - 2) toCenter(r);
		}
	}

	private void toCenter(Racer r) {
		Vec3 c = arena.center();
		cmd.tp(r.name, c.x, c.y, c.z, 0, 0);
	}

	private void battle(int t) {
		List<Racer> fallen = new ArrayList<>();
		int alive = 0;
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (p == null || !r.alive) continue;
			remember(r, p);
			if (p.getY() < Track.Y - 4) {
				if (powers.popBubble(r, p)) {
					toCenter(r);
					push(p, Vec3.ZERO);
					alive++;
				} else {
					fallen.add(r);
				}
			}
			else alive++;
		}
		for (Racer r : fallen) eliminate(r);
		if (phase != Phase.BATTLE) return;
		if (alive <= (solo ? 0 : 1)) {
			end();
			return;
		}
		arena.tick(t);
		// Затянувшийся бой заканчивается сам: все медленно теряют здоровье.
		if (t > 20 * 180 && t % 40 == 0)
			for (Racer r : racers.values()) if (r.alive) cmd.run("damage %s 1 minecraft:out_of_world", r.name);
		if (solo && t > 20 * 60) end();
	}

	private void eliminate(Racer r) {
		if (!r.alive || !racers.containsKey(r.id)) return;
		r.alive = false;
		ServerPlayer p = player(r);
		if (p != null) {
			p.setHealth(p.getMaxHealth());
			p.clearFire();
		}
		cmd.run("effect clear %s", r.name);
		cmd.run("gamemode spectator %s", r.name);
		cmd.tp(r.name, track.arenaX() + 0.5, Track.Y + 14, track.arenaZ() + 0.5, 0, 60);
		cmd.title(r.name, "red", "Ты выбыл", "Смотри, чем всё закончится");
		say("red", r.name + " выбывает!");
	}

	private void end() {
		Racer winner = null;
		for (Racer r : racers.values()) if (r.alive) winner = r;
		enter(Phase.END);
		String text = winner == null ? "Ничья!" : "Победил " + winner.name + "!";
		say("gold", text);
		for (Racer r : racers.values()) {
			cmd.title(r.name, "gold", text, "Сейчас всё вернётся на место");
			cmd.sound(r.name, "ui.toast.challenge_complete", 1);
		}
	}

	private void firework() {
		cmd.run("execute in minecraft:overworld run summon firework_rocket " + (track.arenaX() + random.nextInt(9) - 4) + " "
				+ (Track.Y + 8) + " " + (track.arenaZ() + random.nextInt(9) - 4)
				+ " {LifeTime:20,FireworksItem:{id:\"minecraft:firework_rocket\",count:1,components:{\"minecraft:fireworks\":"
				+ "{explosions:[{shape:\"large_ball\",colors:[I;16766720,5635925]}]}}}}");
	}

	/** Возвращает всех на место и убирает трассу. */
	private void finish() {
		phase = Phase.IDLE;
		tasks.clear();
		temps.clear();
		powers.clear();
		List<Racer> all = new ArrayList<>(racers.values());
		racers.clear();
		for (Racer r : all) {
			ServerPlayer p = player(r);
			if (p != null) saves.restore(p, cmd);
		}
		for (Entity entity : List.copyOf(spawned)) entity.discard();
		spawned.clear();
		track.clear();
		saves.deleteArena();
		track = null;
		arena = null;
	}

	/** Вещи и мобы, упавшие с трассы, не должны попасть в обычный мир. */
	private void killBelow() {
		for (Entity entity : List.copyOf(spawned)) if (!entity.isRemoved() && entity.getY() < Track.Y - 6) entity.discard();
		spawned.removeIf(Entity::isRemoved);
	}

	// ---------- События ----------

	boolean canBreak(Player p, Level level, BlockPos pos) {
		if (phase == Phase.IDLE) return true;
		Racer r = racer(p);
		if (level != track.level || !track.contains(pos)) return r == null;
		Track.Lucky l = track.lucky.get(pos);
		return r != null && l != null && l.lane() == r.lane && phase == Phase.RACE;
	}

	void blockBroken(ServerPlayer p, BlockPos pos, BlockState state) {
		Racer r = racer(p);
		if (phase != Phase.RACE || r == null || !track.lucky.containsKey(pos)) return;
		track.breakLucky(pos);
		cmd.sound(r.name, "block.amethyst_block.break", 1.2);
		if (state.getBlock() == LuckyRace.RED || state.getBlock() == LuckyRace.BLACK) progress(r, Task.RISKY);
		loot.open(r, state.getBlock());
		if (now < doubleLootUntil) loot.open(r, state.getBlock());
	}

	boolean usePower(ServerPlayer p, Power power) {
		Racer r = racer(p);
		if (r == null) {
			cmd.bar(p.getScoreboardName(), "Работает только в лаки-гонке: /lucky join");
			return false;
		}
		return r.alive && (phase == Phase.RACE || phase == Phase.BATTLE) && powers.use(r, p, power);
	}

	boolean meleeWithPower(ServerPlayer attacker, ServerPlayer target) {
		Racer r = racer(attacker);
		Racer other = racer(target);
		return phase == Phase.BATTLE && r != null && other != null && r.alive && other.alive
				&& attacker.getMainHandItem().getItem() instanceof LuckyItem item
				&& powers.melee(r, attacker, target, item.power);
	}

	boolean allowDamage(ServerPlayer p, DamageSource source) {
		Racer r = racer(p);
		if (r == null || phase == Phase.IDLE || ownDamage) return true;
		if (!r.alive || phase == Phase.COUNTDOWN || phase == Phase.PREPARE || phase == Phase.END) return false;
		if (r.mirrorUntil > now && source.getDirectEntity() instanceof Projectile) {
			if (source.getEntity() instanceof ServerPlayer shooter && racer(shooter) != null) hurt(shooter, p, 3);
			cmd.bar(r.name, "Отражено!");
			return false;
		}
		// В гонке нельзя бить соперника руками, только предметами.
		return phase != Phase.RACE || !(source.getDirectEntity() instanceof Player);
	}

	/** Участники не умирают по-настоящему, поэтому ничего не теряют. */
	boolean allowDeath(ServerPlayer p, DamageSource source) {
		Racer r = racer(p);
		if (r == null || phase == Phase.IDLE) return true;
		// Тотем бессмертия срабатывает как обычно.
		if ((phase == Phase.RACE || phase == Phase.BATTLE) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
				&& (p.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || p.getOffhandItem().is(Items.TOTEM_OF_UNDYING))) return true;
		p.setHealth(p.getMaxHealth());
		// Телепорт откладываем на следующий тик, чтобы не вмешиваться в расчёт урона.
		if (phase == Phase.RACE) later(1, () -> fell(r));
		else if (phase == Phase.BATTLE) later(1, () -> eliminate(r));
		return false;
	}

	// ---------- Помощники ----------

	private void checkpoint(Racer r) {
		ServerPlayer p = player(r);
		if (p == null || !racers.containsKey(r.id)) return;
		double z = r.passed == 0 ? track.z + 2.5 : track.wallZ(r.passed - 1) + 1.5;
		cmd.tp(r.name, track.checkpointX(r.lane, r.passed - 1, r.side), Track.Y + 1, z, 0, 10);
		r.boostAt = now + 20;
		push(p, Vec3.ZERO);
		p.clearFire();
		p.setHealth(p.getMaxHealth());
		r.history.clear();
		r.slamAt = -1;
	}

	private void remember(Racer r, ServerPlayer p) {
		r.history.addLast(new Racer.Moment(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.getHealth()));
		if (r.history.size() > 100) r.history.removeFirst();
	}

	void push(ServerPlayer p, Vec3 speed) {
		p.setDeltaMovement(speed);
		p.connection.send(new ClientboundSetEntityMotionPacket(p));
	}

	boolean hurt(ServerPlayer target, ServerPlayer attacker, float amount) {
		ownDamage = true;
		try {
			return target.hurtServer(level(), attacker == null ? level().damageSources().magic() : level().damageSources().playerAttack(attacker), amount);
		} finally {
			ownDamage = false;
		}
	}

	void later(int ticks, Runnable action) {
		tasks.add(new Later(now + ticks, action));
	}

	/** Ставит временный блок, но только в пустое место внутри трассы. */
	boolean temp(BlockPos pos, String name, int ticks) {
		if (!track.contains(pos) || !level().getBlockState(pos).isAir()) return false;
		level().setBlock(pos, Track.state(name), 3);
		temps.add(new Temp(pos.immutable(), name, Track.state("air"), now + ticks));
		return true;
	}

	/** На время меняет твёрдый пол вокруг точки. Блоки удачи, лаву и барьеры не трогает. */
	void replaceFloor(int x, int z, int radius, String name, int ticks) {
		for (int dx = -radius; dx <= radius; dx++)
			for (int dz = -radius; dz <= radius; dz++) {
				BlockPos pos = new BlockPos(x + dx, Track.Y, z + dz);
				BlockState old = level().getBlockState(pos);
				if (dx * dx + dz * dz > radius * radius + 1 || !track.contains(pos) || old.isAir() || !old.getFluidState().isEmpty()
						|| old.getBlock() == Track.state(name).getBlock() || old.getBlock() == Track.state("red_concrete").getBlock()
						|| temps.stream().anyMatch(t -> t.pos().equals(pos))) continue;
				level().setBlock(pos, Track.state(name), Track.QUIET);
				temps.add(new Temp(pos, name, old, now + ticks));
			}
	}

	/** Создаёт существо или предмет и сразу возвращает его. */
	Entity spawn(String type, Vec3 at, String nbt) {
		UUID id = UUID.randomUUID();
		long a = id.getMostSignificantBits();
		long b = id.getLeastSignificantBits();
		cmd.run(String.format(Locale.ROOT, "execute in minecraft:overworld run summon minecraft:%s %.3f %.3f %.3f {UUID:[I;%d,%d,%d,%d],",
				type, at.x, at.y, at.z, (int) (a >> 32), (int) a, (int) (b >> 32), (int) b) + nbt + "}");
		return level().getEntity(id);
	}

	void soundAt(Vec3 at, String sound, double pitch) {
		cmd.run("execute in minecraft:overworld positioned %.2f %.2f %.2f run playsound minecraft:%s master @a[distance=..32] ~ ~ ~ 1 %.2f",
				at.x, at.y, at.z, sound, pitch);
	}

	/** Случайный соперник, который ещё в игре. */
	Racer rival(Racer r) {
		List<Racer> options = new ArrayList<>();
		for (Racer o : racers.values()) if (o != r && o.alive && player(o) != null && (phase != Phase.RACE || o.place == 0)) options.add(o);
		return options.isEmpty() ? null : options.get(random.nextInt(options.size()));
	}

	/** Меняет двух игроков местами. В гонке они меняются и дорожками, и пройденным путём. */
	void swap(Racer a, Racer b) {
		ServerPlayer pa = player(a);
		ServerPlayer pb = player(b);
		if (pa == null || pb == null || a == b || phase == Phase.RACE && (a.place > 0 || b.place > 0)) return;
		Vec3 va = pa.position();
		Vec3 vb = pb.position();
		if (phase == Phase.RACE) {
			swapProgress(a, b);
			// Если один из них как раз падал, оба начнут с контрольной точки.
			if (Math.min(va.y, vb.y) < Track.Y) {
				checkpoint(a);
				checkpoint(b);
				return;
			}
		}
		cmd.tp(a.name, vb.x, vb.y, vb.z, pb.getYRot(), pb.getXRot());
		cmd.tp(b.name, va.x, va.y, va.z, pa.getYRot(), pa.getXRot());
		a.history.clear();
		b.history.clear();
		soundAt(va, "entity.enderman.teleport", 1);
	}

	private void swapProgress(Racer a, Racer b) {
		int lane = a.lane, passed = a.passed, side = a.side;
		Vec3 ground = a.ground;
		a.lane = b.lane;
		a.passed = b.passed;
		a.side = b.side;
		a.ground = b.ground;
		b.lane = lane;
		b.passed = passed;
		b.side = side;
		b.ground = ground;
	}

	void wave(Vec3 speed) {
		for (Racer r : racers.values()) {
			ServerPlayer p = player(r);
			if (r.alive && p != null && p.onGround()) push(p, speed);
		}
	}

	/** Засчитывает шаг тайного задания. */
	void progress(Racer r, Task task) {
		if (r.task != task || r.taskDone || phase != Phase.RACE) return;
		if (++r.taskCount < task.goal) {
			cmd.tell(r.name, "light_purple", "Тайное задание: " + r.taskCount + "/" + task.goal);
			return;
		}
		completeTask(r);
	}

	private void completeTask(Racer r) {
		r.taskDone = true;
		cmd.title(r.name, "light_purple", "Задание выполнено!", "Перед битвой получишь бонус");
		cmd.sound(r.name, "entity.player.levelup", 1.2);
	}

	private void giveTask(Racer r) {
		List<Task> options = new ArrayList<>();
		for (Task t : Task.values()) if (!solo || !t.needsRival) options.add(t);
		r.task = options.get(random.nextInt(options.size()));
		if (r.task.gift != null) loot.give(r, r.task.gift);
		cmd.tell(r.name, "light_purple", "Тайное задание: " + r.task.text + ". Соперники его не видят.");
	}

	// ---------- События гонки ----------

	void event(int number) {
		List<Racer> running = new ArrayList<>();
		for (Racer r : racers.values()) if (r.place == 0 && player(r) != null) running.add(r);
		if (number == 4 && running.size() < 2) number = 1;
		String[] names = {"Низкая гравитация", "Все ускорены", "Туман", "Метеоритный дождь", "Обмен дорожками", "Двойная добыча"};
		for (Racer r : racers.values()) {
			cmd.title(r.name, "aqua", names[number], "Событие гонки");
			cmd.sound(r.name, "block.bell.use", 1);
		}
		switch (number) {
			case 0 -> {
				for (Racer r : running) {
					cmd.run("attribute %s minecraft:gravity modifier add luckyrace:moon -0.55 add_multiplied_base", r.name);
					later(300, () -> cmd.run("attribute %s minecraft:gravity modifier remove luckyrace:moon", r.name));
				}
			}
			case 1 -> { for (Racer r : running) cmd.effect(r.name, "speed", 12, 2); }
			case 2 -> { for (Racer r : running) cmd.effect(r.name, "darkness", 10, 0); }
			case 3 -> {
				for (int i = 0; i < 16; i++) later(i * 12, () -> {
					if (phase != Phase.RACE) return;
					for (Racer r : running) if (r.place == 0)
						cmd.run("execute at %s run summon falling_block ~%d ~14 ~%d {BlockState:{Name:\"minecraft:magma_block\"},Time:1,"
								+ "HurtEntities:1b,FallHurtAmount:0.5f,FallHurtMax:4,DropItem:0b,CancelDrop:1b}", r.name, random.nextInt(5) - 2, random.nextInt(8) - 1);
				});
			}
			case 4 -> {
				for (int i = 0; i + 1 < running.size(); i++) swapProgress(running.get(i), running.get(i + 1));
				for (Racer r : running) checkpoint(r);
			}
			default -> doubleLootUntil = now + 400;
		}
	}

	private void say(String color, String text) {
		for (Racer r : racers.values()) cmd.tell(r.name, color, text);
	}
}
