package dev.diyor.tower;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Лобби, оба режима, улучшения героев и общие правила. */
final class Game {
	enum Mode { COOP, RACE }

	static final int MAX_PLAYERS = 4;
	private static final int CARD_TIME = 20 * 25;
	private static final int DOWN_TIME = 20 * 60;
	private static final int FAST_FLOOR = 20 * 75;

	private record Later(int at, Runnable action) {}

	private final Random random = new Random();
	private final Set<UUID> lobby = new LinkedHashSet<>();
	private final List<Run> runs = new ArrayList<>();
	private final List<Later> tasks = new ArrayList<>();
	private final List<Entity> spawned = new ArrayList<>();

	private MinecraftServer server;
	private Tower tower;
	private int now;
	private int startedAt;
	private int endAt = -1;
	private int idle;
	private boolean ownDamage;

	Saves saves;
	Cmd cmd;
	Mode mode = Mode.COOP;
	Difficulty difficulty = Difficulty.NORMAL;

	int now() { return now; }
	int startedAt() { return startedAt; }
	boolean active() { return tower != null; }
	List<Run> runs() { return runs; }

	ServerPlayer player(Hero h) {
		return server.getPlayerList().getPlayer(h.id);
	}

	Run runOf(UUID id) {
		for (Run r : runs) for (Hero h : r.heroes) if (h.id.equals(id)) return r;
		return null;
	}

	Hero hero(UUID id) {
		for (Run r : runs) for (Hero h : r.heroes) if (h.id.equals(id)) return h;
		return null;
	}

	// ---------- Сервер ----------

	void serverStarted(MinecraftServer started) {
		server = started;
		cmd = new Cmd(started);
		saves = new Saves(started);
		int[] old = saves.loadArena();
		if (old != null) {
			new Tower(started.overworld(), old[0], old[1], old[2]).clear();
			saves.deleteArena();
		}
	}

	void serverStopping() {
		if (active()) finish();
		lobby.clear();
	}

	void playerJoined(ServerPlayer p) {
		if (hero(p.getUUID()) == null && saves.has(p)) saves.restore(p, cmd);
	}

	void playerLeft(ServerPlayer p) {
		lobby.remove(p.getUUID());
		drop(p.getUUID());
	}

	private void drop(UUID id) {
		Run r = runOf(id);
		if (r == null) return;
		Hero h = hero(id);
		r.heroes.remove(h);
		say("gray", h.name + " покинул башню");
		if (r.heroes.isEmpty()) {
			r.cleanFloor();
			r.stage = Run.Stage.LOST;
			r.finishedAt = now;
		} else if (r.stage == Run.Stage.ROOM && r.playing().isEmpty()) {
			lose(r);
		}
		checkEnd();
	}

	void entityAppeared(Entity e) {
		if (tower != null && !(e instanceof Player) && e.level() == tower.level && tower.near(e.getX(), e.getY(), e.getZ())) spawned.add(e);
	}

	// ---------- Команды ----------

	void join(ServerPlayer p) {
		String name = p.getScoreboardName();
		if (active()) cmd.tell(name, "red", "Башня занята, дождись конца забега.");
		else if (lobby.size() >= MAX_PLAYERS && !lobby.contains(p.getUUID())) cmd.tell(name, "red", "Уже набралось 4 игрока.");
		else if (lobby.add(p.getUUID())) {
			cmd.run("tellraw @a {\"text\":%s,\"color\":\"gold\"}", Cmd.quote(name + " идёт в Башню испытаний (" + lobby.size() + "/4). Вступить: /tower join"));
			cmd.tell(name, "yellow", "Старт: /tower coop (вместе) или /tower race (наперегонки). Сложность сейчас: " + difficulty.title);
		} else cmd.tell(name, "yellow", "Ты уже в списке.");
	}

	void leave(ServerPlayer p) {
		String name = p.getScoreboardName();
		if (lobby.remove(p.getUUID())) cmd.tell(name, "yellow", "Ты вышел из списка.");
		else if (hero(p.getUUID()) != null) {
			drop(p.getUUID());
			saves.restore(p, cmd);
		} else cmd.tell(name, "yellow", "Ты не в башне.");
	}

	void stop(ServerPlayer p) {
		if (!active()) cmd.tell(p.getScoreboardName(), "yellow", "Забег не идёт.");
		else if (hero(p.getUUID()) == null) cmd.tell(p.getScoreboardName(), "red", "Остановить забег может только участник.");
		else {
			say("yellow", p.getScoreboardName() + " остановил забег");
			finish();
		}
	}

	void setDifficulty(ServerPlayer p, Difficulty d) {
		if (active()) {
			cmd.tell(p.getScoreboardName(), "red", "Сложность меняют до старта.");
			return;
		}
		difficulty = d;
		cmd.run("tellraw @a {\"text\":%s,\"color\":\"gold\"}", Cmd.quote("Башня испытаний: сложность теперь " + d.title));
	}

	void help(ServerPlayer p) {
		for (String line : new String[] {
			"Башня испытаний: 10 этажей, боссы на 5 и 10. Вещи вернутся после забега.",
			"/tower join, потом /tower coop (вместе) или /tower race (наперегонки).",
			"После этажа выбери карту: нажми ПКМ с картой в руке или на строку в чате.",
			"Кооператив: стой рядом с упавшим 3 секунды, чтобы поднять. Осколки трать в /tower shop.",
			"Гонка: погиб, начинаешь этаж заново через 10 секунд. Быстрый этаж даёт саботаж.",
			"Красная метка на полу: через полторы секунды туда ударят.",
			"Ещё: /tower difficulty easy|normal|hard|nightmare, top, leave, stop"}) cmd.tell(p.getScoreboardName(), "yellow", line);
	}

	void shop(ServerPlayer p) {
		String name = p.getScoreboardName();
		cmd.tell(name, "gold", "Осколков: " + saves.shards(p.getUUID()) + ". Улучшения навсегда, работают в кооперативе:");
		for (Perk perk : Perk.values()) {
			int level = saves.perk(p.getUUID(), perk);
			String price = level >= perk.max ? "максимум" : perk.cost(level) + " осколков, нажми, чтобы купить";
			click(name, perk.title + " " + level + "/" + perk.max + ": " + perk.text + " (" + price + ")", "aqua", "/tower buy " + perk.name().toLowerCase(Locale.ROOT));
		}
	}

	void buy(ServerPlayer p, Perk perk) {
		if (active()) cmd.tell(p.getScoreboardName(), "red", "Покупать можно только вне забега.");
		else if (saves.buy(p.getUUID(), perk)) {
			cmd.tell(p.getScoreboardName(), "green", "Куплено: " + perk.title);
			shop(p);
		} else cmd.tell(p.getScoreboardName(), "red", "Не хватает осколков или уже максимум.");
	}

	void top(ServerPlayer p) {
		boolean any = false;
		for (Mode m : Mode.values()) for (Difficulty d : Difficulty.values()) {
			String key = m + "." + d;
			int time = saves.recordTime(key);
			if (time < 0) continue;
			any = true;
			cmd.tell(p.getScoreboardName(), "gold", (m == Mode.COOP ? "Вместе" : "Гонка") + ", " + d.title + ": " + time(time) + ", " + saves.recordNames(key));
		}
		if (!any) cmd.tell(p.getScoreboardName(), "yellow", "Рекордов пока нет.");
	}

	void click(String name, String text, String color, String command) {
		cmd.run("tellraw " + name + " {\"text\":" + Cmd.quote(text) + ",\"color\":\"" + color + "\",\"click_event\":{\"action\":\"run_command\",\"command\":\"" + command + "\"}}");
	}

	// ---------- Старт и конец ----------

	void start(ServerPlayer starter, Mode chosen, long seed) {
		String name = starter.getScoreboardName();
		if (active()) {
			cmd.tell(name, "red", "Забег уже идёт.");
			return;
		}
		if (!lobby.contains(starter.getUUID())) {
			cmd.tell(name, "red", "Сначала вступи: /tower join");
			return;
		}
		if (server.overworld().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) {
			cmd.tell(name, "red", "На мирной сложности враги исчезают. Поставь в игре лёгкую или выше.");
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
			// Игрок в другой мини-игре потерял бы её вещи.
			if (saves.has(p) || p.getY() > Tower.BASE - 10) {
				cmd.tell(name, "red", p.getScoreboardName() + " не готов: пусть спустится на землю, закончит другую игру или перезайдёт.");
				return;
			}
			players.add(p);
		}
		mode = chosen;
		int bx = starter.blockPosition().getX();
		int bz = starter.blockPosition().getZ();
		Tower planned = new Tower(server.overworld(), bx, bz, mode == Mode.COOP ? 1 : players.size());
		if (!planned.isFree()) {
			cmd.tell(name, "red", "В небе над этим местом что-то построено или слишком высокие горы. Отойди и попробуй снова.");
			return;
		}
		try {
			for (ServerPlayer p : players) {
				p.closeContainer();
				saves.save(p);
			}
			saves.saveArena(bx, bz, planned.towers);
		} catch (Exception e) {
			TowerMod.LOG.error("Cannot save players, run cancelled", e);
			for (ServerPlayer p : players) saves.restore(p, cmd);
			cmd.tell(name, "red", "Не удалось сохранить вещи, забег отменён.");
			return;
		}
		tower = planned;
		startedAt = now;
		endAt = -1;
		for (int i = 0; i < planned.towers; i++) runs.add(new Run(this, i, tower, seed));
		for (int i = 0; i < players.size(); i++) {
			ServerPlayer p = players.get(i);
			Hero h = new Hero(p);
			runs.get(mode == Mode.COOP ? 0 : i).heroes.add(h);
			p.getInventory().clearContent();
			Saves.clearBuffs(h.name, cmd);
			cmd.run("attribute %s minecraft:safe_fall_distance modifier add trialtower:fall 40 add_value", h.name);
			kit(h);
			perks(h);
			p.setHealth(p.getMaxHealth());
		}
		lobby.clear();
		for (Run r : runs) r.enter(0);
		say("gold", mode == Mode.COOP ? "Вместе до вершины! Сложность: " + difficulty.title : "Кто первым победит Хозяина? Сложность: " + difficulty.title);
	}

	private void kit(Hero h) {
		String n = h.name;
		cmd.run("item replace entity " + n + " hotbar.0 with iron_sword[unbreakable={}]");
		cmd.run("item replace entity " + n + " hotbar.1 with bow[unbreakable={},enchantments={\"minecraft:infinity\":1}]");
		cmd.run("item replace entity " + n + " hotbar.2 with cooked_beef 24");
		cmd.run("item replace entity " + n + " hotbar.3 with golden_apple " + (difficulty == Difficulty.EASY ? 6 : 4));
		cmd.run("item replace entity " + n + " inventory.0 with arrow 1");
		cmd.run("item replace entity " + n + " weapon.offhand with shield[unbreakable={}]");
		if (difficulty.level == 0) armor(h, "iron", "iron");
		else armor(h, "chainmail", "chainmail");
	}

	private void armor(Hero h, String top, String bottom) {
		String[][] parts = {{"head", top + "_helmet"}, {"chest", top + "_chestplate"}, {"legs", bottom + "_leggings"}, {"feet", bottom + "_boots"}};
		for (String[] p : parts) cmd.run("item replace entity " + h.name + " armor." + p[0] + " with " + p[1] + "[unbreakable={}]");
	}

	/** Снаряжение растёт вместе с этажами, чтобы удача в картах не решала всё. */
	private void gear(Hero h, int cleared) {
		String n = h.name;
		switch (cleared) {
			case 2 -> armor(h, "iron", "iron");
			case 4 -> swap(n, "iron_sword", "diamond_sword[unbreakable={}]");
			case 5 -> swap(n, "bow", "bow[unbreakable={},enchantments={\"minecraft:infinity\":1,\"minecraft:power\":2}]");
			case 6 -> armor(h, "diamond", "iron");
			case 8 -> {
				armor(h, "diamond", "diamond");
				swap(n, "diamond_sword", "netherite_sword[unbreakable={},enchantments={\"minecraft:sharpness\":2}]");
			}
			default -> { return; }
		}
		cmd.tell(n, "green", "Снаряжение улучшено!");
	}

	private void swap(String name, String old, String item) {
		cmd.run("clear " + name + " " + old);
		cmd.run("give " + name + " " + item);
	}

	private void perks(Hero h) {
		if (mode != Mode.COOP) return;
		int health = saves.perk(h.id, Perk.HEALTH), power = saves.perk(h.id, Perk.POWER), armor = saves.perk(h.id, Perk.ARMOR);
		modifier(h, "max_health", "perk", health * 2, "add_value");
		modifier(h, "attack_damage", "perk", power * 0.05, "add_multiplied_total");
		modifier(h, "armor", "perk", armor, "add_value");
		int apples = saves.perk(h.id, Perk.SUPPLIES);
		if (apples > 0) cmd.run("give %s golden_apple %d", h.name, apples);
	}

	private void modifier(Hero h, String attribute, String id, double value, String operation) {
		cmd.run("attribute %s minecraft:%s modifier remove trialtower:%s", h.name, attribute, id);
		if (value != 0) cmd.run("attribute %s minecraft:%s modifier add trialtower:%s %.3f %s", h.name, attribute, id, value, operation);
	}

	private void applyUpgrades(Hero h) {
		modifier(h, "attack_damage", "power", 0.15 * h.level(Upgrade.POWER), "add_multiplied_total");
		modifier(h, "max_health", "health", 4 * h.level(Upgrade.HEALTH), "add_value");
		modifier(h, "armor", "armor", 3 * h.level(Upgrade.ARMOR), "add_value");
		modifier(h, "movement_speed", "speed", 0.10 * h.level(Upgrade.SPEED), "add_multiplied_base");
		modifier(h, "attack_speed", "haste", 0.15 * h.level(Upgrade.HASTE), "add_multiplied_base");
		modifier(h, "entity_interaction_range", "reach", 0.7 * h.level(Upgrade.REACH), "add_value");
		modifier(h, "jump_strength", "jump", 0.07 * h.level(Upgrade.JUMP), "add_value");
	}

	void floorModifiers(Hero h, Curse curse) {
		cmd.run("effect clear %s", h.name);
		modifier(h, "max_health", "glass", curse == Curse.GLASS ? -6 : 0, "add_value");
		modifier(h, "jump_strength", "heavy", curse == Curse.HEAVY ? -0.08 : 0, "add_value");
		modifier(h, "movement_speed", "slow", curse == Curse.SLOW ? -0.12 : 0, "add_multiplied_base");
		ServerPlayer p = player(h);
		if (p != null && p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
	}

	/** Возвращает всех на место и убирает башни. */
	void finish() {
		List<Hero> all = new ArrayList<>();
		for (Run r : runs) {
			r.cleanFloor();
			all.addAll(r.heroes);
		}
		runs.clear();
		tasks.clear();
		for (Hero h : all) {
			ServerPlayer p = player(h);
			if (p != null) saves.restore(p, cmd);
		}
		for (Entity e : List.copyOf(spawned)) e.discard();
		spawned.clear();
		tower.clear();
		saves.deleteArena();
		tower = null;
		idle = 0;
	}

	// ---------- Тик ----------

	void tick() {
		if (!active()) {
			// Подбираем то, что могло остаться в выгруженных чанках или после вылета сервера.
			if (++idle % 400 == 20) cmd.run("kill @e[tag=trialtower]");
			return;
		}
		now++;
		List<Later> due = new ArrayList<>();
		for (Iterator<Later> it = tasks.iterator(); it.hasNext();) {
			Later l = it.next();
			if (l.at() <= now) {
				due.add(l);
				it.remove();
			}
		}
		for (Later l : due) l.action().run();
		for (Run r : List.copyOf(runs)) r.tick();
		if (now % 10 == 0) for (Run r : runs) hud(r);
		if (now % 100 == 0) spawned.removeIf(Entity::isRemoved);
		if (runs.stream().allMatch(r -> r.heroes.isEmpty())) endAt = now;
		if (endAt >= 0 && now >= endAt) finish();
	}

	private void hud(Run r) {
		StringBuilder text = new StringBuilder("Этаж " + (r.floor + 1) + "/10");
		if (r.stage == Run.Stage.ROOM) text.append("  |  ").append(r.room.goal());
		else if (r.stage == Run.Stage.CARDS) text.append("  |  Выбери карту: ").append(Math.max(0, (r.cardsUntil - now) / 20)).append(" с");
		text.append("  |  ").append(r.time());
		if (runs.size() > 1) for (Run o : runs) if (o != r && !o.heroes.isEmpty()) text.append("  |  ").append(o.heroes.get(0).name).append(": ").append(o.floor + 1);
		for (Hero h : r.heroes) {
			if (h.state == Hero.State.DOWN) cmd.bar(h.name, "Ты упал! Пусть друг постоит рядом. " + Math.max(0, (h.downUntil - now) / 20) + " с");
			else if (h.state == Hero.State.OUT && mode == Mode.RACE) cmd.bar(h.name, "Этаж начнётся заново через " + Math.max(0, (h.backAt - now) / 20) + " с");
			else cmd.bar(h.name, text.toString());
		}
	}

	void tickHero(Run r, Hero h) {
		ServerPlayer p = player(h);
		if (p == null) return;
		if (h.dizzyUntil > now && now % 12 == 0) cmd.run("execute as %s at @s run tp @s ~ ~ ~ ~%d ~", h.name, random.nextBoolean() ? 55 : -55);
		switch (h.state) {
			case DOWN -> down(r, h, p);
			case OUT -> {
				if (mode == Mode.RACE && now >= h.backAt) {
					p.setHealth(p.getMaxHealth());
					r.enter(r.floor);
				}
			}
			case PLAY -> {
				Vec3 at = r.local(p);
				if (Math.abs(at.x) > 11 || Math.abs(at.z) > 11 || at.y < 0 || at.y > Tower.HEIGHT) r.place(h);
				if (p.onGround()) h.jumped = false;
				else if (h.level(Upgrade.DOUBLE_JUMP) > 0 && p.isShiftKeyDown() && !h.jumped) {
					h.jumped = true;
					Vec3 look = p.getLookAngle();
					push(p, new Vec3(look.x * 0.35, 0.55, look.z * 0.35));
					cmd.sound(h.name, "entity.wind_charge.wind_burst", 1.4);
				}
				if (h.level(Upgrade.REGEN) > 0 && now % 100 == 0) p.heal(h.level(Upgrade.REGEN));
				if (h.level(Upgrade.FIRE_TRAIL) > 0 && now % 15 == 0)
					for (LivingEntity m : around(r, p.position(), 2.6)) {
						damage(m, 1.5F * h.level(Upgrade.FIRE_TRAIL), h);
						m.setRemainingFireTicks(40);
					}
				if (now % 200 == 0) cmd.run("effect give %s minecraft:saturation 1 0 true", h.name);
			}
		}
	}

	private void down(Run r, Hero h, ServerPlayer p) {
		if (p.position().distanceTo(h.downAt) > 0.6) cmd.tp(h.name, h.downAt.x, h.downAt.y, h.downAt.z, p.getYRot(), p.getXRot());
		if (now % 20 == 0) {
			cmd.effect(h.name, "slowness", 2, 6);
			cmd.effect(h.name, "glowing", 2, 0);
			cmd.effect(h.name, "weakness", 2, 9);
		}
		for (Hero friend : r.playing()) {
			if (player(friend).position().distanceTo(h.downAt) > 2.3) continue;
			h.revive++;
			int need = Math.max(20, 60 - 15 * saves.perk(friend.id, Perk.MEDIC));
			if (h.revive % 20 == 0) cmd.bar(friend.name, "Поднимаешь " + h.name + ": " + h.revive * 100 / need + "%");
			if (h.revive >= need) {
				h.state = Hero.State.PLAY;
				h.safeUntil = now + 60;
				cmd.run("effect clear %s", h.name);
				p.setHealth(p.getMaxHealth() * 0.4F);
				say("green", friend.name + " поднял " + h.name);
				return;
			}
		}
		if (now >= h.downUntil) {
			h.state = Hero.State.OUT;
			cmd.run("effect clear %s", h.name);
			cmd.run("gamemode spectator %s", h.name);
			say("red", h.name + " выбыл до следующего этажа");
		}
	}

	// ---------- Этаж пройден, карты, саботаж ----------

	void floorDone(Run r) {
		r.cleanFloor();
		r.doneFloors++;
		boolean fast = now - r.floorStart < FAST_FLOOR;
		for (Hero h : r.heroes) {
			ServerPlayer p = player(h);
			if (p == null) continue;
			if (!h.playing()) {
				h.state = Hero.State.PLAY;
				r.place(h);
				p.setHealth(p.getMaxHealth() * 0.4F);
			}
			cmd.run("effect clear %s", h.name);
			p.clearFire();
			p.heal(p.getMaxHealth() * (difficulty.rest() + 0.4F * h.level(Upgrade.HEALER)));
			cmd.title(h.name, "green", "Этаж пройден!", "Время: " + time(now - r.floorStart));
			cmd.sound(h.name, "ui.toast.challenge_complete", 1.2);
			gear(h, r.doneFloors);
			if (mode == Mode.COOP) {
				int shards = difficulty.shards * (r.room instanceof Bosses.Boss ? 8 : 2);
				saves.addShards(h.id, shards);
				cmd.tell(h.name, "aqua", "+" + shards + " осколков");
			}
		}
		if (r.floor + 1 >= Tower.FLOORS) {
			win(r);
			return;
		}
		r.stage = Run.Stage.CARDS;
		r.cardsUntil = now + CARD_TIME;
		for (Hero h : r.heroes) {
			offer(h);
			if (mode == Mode.RACE && fast && runs.size() > 1 && h.sabotages < 3) {
				h.sabotages++;
				cmd.run("give %s trialtower:sabotage 1", h.name);
				cmd.tell(h.name, "light_purple", "Быстрый этаж! Держи саботаж: ПКМ, чтобы помешать лидеру.");
			}
		}
	}

	private void offer(Hero h) {
		List<Upgrade> options = new ArrayList<>();
		for (Upgrade u : Upgrade.values()) if (h.level(u) < u.max) options.add(u);
		Collections.shuffle(options, random);
		int count = Math.min(options.size(), 3 + (mode == Mode.COOP ? saves.perk(h.id, Perk.CHOICE) : 0));
		h.cards = new ArrayList<>(options.subList(0, count));
		cmd.tell(h.name, "gold", "Выбери улучшение (ПКМ с картой или нажми на строку):");
		for (int i = 0; i < count; i++) {
			Upgrade u = h.cards.get(i);
			String level = u.max > 1 ? " " + (h.level(u) + 1) + "/" + u.max : "";
			click(h.name, (i + 1) + ". " + u.title + level + ": " + u.text, "yellow", "/tower pick " + (i + 1));
			cmd.run("give " + h.name + " trialtower:card_" + (i + 1)
					+ "[item_name={text:" + Cmd.quote(u.title + level) + ",color:\"gold\"},lore=[{text:" + Cmd.quote(u.text) + ",color:\"yellow\",italic:false}]]");
		}
	}

	void pick(Hero h, int index) {
		if (index < 0 || index >= h.cards.size()) return;
		Upgrade u = h.cards.get(index);
		h.cards = new ArrayList<>();
		h.upgrades.merge(u, 1, Integer::sum);
		for (int i = 1; i <= 4; i++) cmd.run("clear %s trialtower:card_%d", h.name, i);
		applyUpgrades(h);
		cmd.title(h.name, "gold", u.title, u.text);
		cmd.sound(h.name, "entity.player.levelup", 1.4);
	}

	void pick(ServerPlayer p, int index) {
		Hero h = hero(p.getUUID());
		if (h == null || h.cards.isEmpty()) cmd.tell(p.getScoreboardName(), "yellow", "Сейчас нечего выбирать.");
		else pick(h, index);
	}

	/** Возвращает true, если предмет потрачен. */
	boolean sabotage(ServerPlayer p) {
		Hero h = hero(p.getUUID());
		Run mine = runOf(p.getUUID());
		if (h == null || mode != Mode.RACE) return false;
		Run target = null;
		for (Run r : runs) if (r != mine && r.stage == Run.Stage.ROOM && !r.playing().isEmpty() && (target == null || r.floor > target.floor)) target = r;
		if (target == null) {
			cmd.bar(h.name, "Соперник сейчас отдыхает, попробуй чуть позже");
			return false;
		}
		Hero victim = target.playing().get(0);
		String what;
		switch (random.nextInt(3)) {
			case 0 -> {
				for (int i = 0; i < 3; i++) {
					Vec3 at = player(victim).position();
					Entity e = target.wave(random, new Vec3(at.x, at.y, at.z));
					if (e != null) e.setDeltaMovement(new Vec3(random.nextDouble() - 0.5, 0.3, random.nextDouble() - 0.5));
				}
				what = "враги рядом";
			}
			case 1 -> {
				cmd.effect(victim.name, "blindness", 7, 0);
				what = "темнота";
			}
			default -> {
				victim.dizzyUntil = now + 120;
				what = "головокружение";
			}
		}
		cmd.title(victim.name, "red", "Саботаж!", h.name + ": " + what);
		cmd.sound(victim.name, "entity.witch.celebrate", 1);
		cmd.tell(h.name, "light_purple", victim.name + " получил: " + what);
		return true;
	}

	private void win(Run r) {
		r.stage = Run.Stage.WON;
		r.finishedAt = now;
		int time = now - startedAt;
		StringBuilder names = new StringBuilder();
		for (Hero h : r.heroes) names.append(names.isEmpty() ? "" : ", ").append(h.name);
		say("gold", names + (r.heroes.size() > 1 ? " покорили" : " покорил") + " башню за " + time(time) + "!");
		if (saves.record(mode + "." + difficulty, names.toString(), time)) say("light_purple", "Новый рекорд!");
		for (Hero h : r.heroes) {
			cmd.title(h.name, "gold", "Победа!", time(time));
			for (int i = 0; i < 6; i++) later(i * 15, () -> cmd.run("execute at " + h.name + " run summon firework_rocket ~ ~1 ~ {LifeTime:8,FireworksItem:{id:\"minecraft:firework_rocket\",count:1,"
					+ "components:{\"minecraft:fireworks\":{explosions:[{shape:\"star\",colors:[I;16766720,5635925]}]}}}}"));
		}
		if (mode == Mode.RACE) for (Run o : runs) if (o != r && !o.heroes.isEmpty()) {
			o.cleanFloor();
			o.stage = Run.Stage.LOST;
			o.finishedAt = now;
			for (Hero h : o.heroes) {
				h.cards = new ArrayList<>();
				cmd.title(h.name, "red", "Башня взята", "Победил " + names);
			}
		}
		results();
	}

	/** Все участники упали: кооперативный забег окончен. */
	void lose(Run r) {
		if (r.stage == Run.Stage.LOST) return;
		r.cleanFloor();
		r.stage = Run.Stage.LOST;
		r.finishedAt = now;
		for (Hero h : r.heroes) {
			cmd.title(h.name, "red", "Башня победила", "Пройдено этажей: " + r.doneFloors);
			cmd.sound(h.name, "entity.wither.death", 1);
		}
		results();
	}

	private void results() {
		List<Run> order = new ArrayList<>(runs);
		order.sort(Comparator.comparingInt((Run r) -> r.stage == Run.Stage.WON ? -100 : -r.doneFloors));
		for (Run r : order) for (Hero h : r.heroes) say("yellow", h.name + ": этажей " + r.doneFloors + ", врагов " + h.kills + ", падений " + h.deaths);
		if (mode == Mode.COOP) say("aqua", "Осколки ждут в /tower shop");
		endAt = now + 160;
	}

	private void checkEnd() {
		if (!active() || endAt >= 0) return;
		boolean anyone = false;
		for (Run r : runs) if (!r.heroes.isEmpty() && (r.stage == Run.Stage.ROOM || r.stage == Run.Stage.CARDS)) anyone = true;
		if (!anyone) endAt = now + 1;
	}

	// ---------- Урон ----------

	private List<LivingEntity> around(Run r, Vec3 at, double radius) {
		List<LivingEntity> list = new ArrayList<>();
		for (LivingEntity m : List.copyOf(r.mobs())) if (m.isAlive() && m.position().distanceTo(at) <= radius) list.add(m);
		return list;
	}

	/** Дополнительный урон от улучшений. Не запускает улучшения ещё раз. */
	private void damage(LivingEntity m, float amount, Hero h) {
		if (!m.isAlive() || amount <= 0) return;
		float left = m.getHealth() - amount;
		if (left > 0) {
			m.setHealth(left);
			return;
		}
		ServerPlayer p = h == null ? null : player(h);
		boolean before = ownDamage;
		ownDamage = true;
		try {
			m.setInvulnerableTime(0);
			m.hurtServer(tower.level, p == null ? tower.level.damageSources().magic() : tower.level.damageSources().playerAttack(p), 10000);
		} finally {
			ownDamage = before;
		}
	}

	void afterDamage(LivingEntity victim, DamageSource source, float taken) {
		if (!active() || ownDamage || taken <= 0) return;
		if (victim instanceof ServerPlayer p) {
			Hero h = hero(p.getUUID());
			if (h != null && h.level(Upgrade.THORNS) > 0 && source.getEntity() instanceof LivingEntity m && !(m instanceof Player))
				damage(m, taken * 0.4F * h.level(Upgrade.THORNS), h);
			return;
		}
		if (!(source.getEntity() instanceof ServerPlayer p)) return;
		Hero h = hero(p.getUUID());
		Run r = runOf(p.getUUID());
		if (h == null || !r.mobs().contains(victim)) return;
		boolean strong = r.room instanceof Bosses.Boss b && b.body == victim || r.room instanceof FightRooms.Elite;
		float bonus = 0;
		if (source.getDirectEntity() instanceof Projectile) bonus += 0.4F * h.level(Upgrade.ARCHER) + 0.15F * h.level(Upgrade.POWER);
		if (random.nextInt(100) < 20 * h.level(Upgrade.CRIT)) {
			bonus += 1;
			cmd.sound(h.name, "entity.player.attack.crit", 1.2);
		}
		bonus += 0.5F * h.level(Upgrade.BERSERK) * (1 - p.getHealth() / p.getMaxHealth());
		if (strong) bonus += 0.25F * h.level(Upgrade.HUNTER);
		float total = taken * (1 + bonus);
		if (h.level(Upgrade.VAMPIRE) > 0) p.heal(Math.min(4, total * 0.08F * h.level(Upgrade.VAMPIRE)));
		if (h.level(Upgrade.FROST) > 0) cmd.run("effect give %s minecraft:slowness 2 1", victim.getUUID().toString());
		if (h.level(Upgrade.BLEED) > 0) for (int i = 1; i <= 4; i++) later(i * 20, () -> { if (active()) damage(victim, h.level(Upgrade.BLEED), h); });
		if (h.level(Upgrade.LIGHTNING) > 0 && ++h.hits % 5 == 0) {
			bolt(victim.position());
			for (LivingEntity m : around(r, victim.position(), 3.5)) if (m != victim) damage(m, 5 * h.level(Upgrade.LIGHTNING), h);
			bonus += 0.5F;
		}
		damage(victim, taken * bonus, h);
		if (h.level(Upgrade.EXECUTE) > 0 && victim.isAlive() && !strong && victim.getHealth() < victim.getMaxHealth() * 0.15F) damage(victim, 10000, h);
	}

	void afterDeath(LivingEntity victim, DamageSource source) {
		if (!active() || victim instanceof Player) return;
		for (Run r : runs) {
			if (!r.mobs().contains(victim)) continue;
			r.mobDied(victim);
			Hero h = source.getEntity() instanceof ServerPlayer p ? hero(p.getUUID()) : null;
			if (h == null) return;
			h.kills++;
			int level = h.level(Upgrade.BLAST);
			if (level > 0) {
				Vec3 at = victim.position();
				// На следующем тике, чтобы цепочка взрывов не вкладывалась сама в себя.
				later(2, () -> {
					boom(at);
					for (LivingEntity m : around(r, at, 3)) damage(m, 4 * level, h);
				});
			}
			return;
		}
	}

	boolean allowDamage(ServerPlayer p, DamageSource source) {
		Hero h = hero(p.getUUID());
		if (h == null) return true;
		Run r = runOf(p.getUUID());
		if (r.stage != Run.Stage.ROOM || !h.playing() || h.safeUntil > now) return false;
		if (source.getEntity() instanceof Player) return false;
		if (ownDamage || !(source.getEntity() instanceof LivingEntity)) return true;
		if (random.nextInt(100) < 12 * h.level(Upgrade.DODGE)) {
			cmd.bar(h.name, "Уворот!");
			return false;
		}
		if (h.level(Upgrade.SHIELD) > 0 && now >= h.shieldAt) {
			h.shieldAt = now + 400 / h.level(Upgrade.SHIELD);
			h.safeUntil = now + 10;
			cmd.bar(h.name, "Энергощит!");
			cmd.sound(h.name, "item.shield.block", 1.4);
			return false;
		}
		return true;
	}

	/** Участники не умирают по-настоящему, поэтому ничего не теряют. */
	boolean allowDeath(ServerPlayer p) {
		Hero h = hero(p.getUUID());
		if (h == null) return true;
		Run r = runOf(p.getUUID());
		p.setHealth(p.getMaxHealth());
		if (!h.playing() || r.stage != Run.Stage.ROOM) return false;
		if (h.chancesUsed < difficulty.freeChances() + h.level(Upgrade.SECOND_CHANCE)) {
			h.chancesUsed++;
			h.safeUntil = now + 60;
			p.setHealth(p.getMaxHealth() / 2);
			cmd.title(h.name, "gold", "Второй шанс!", "Осталось: " + (difficulty.freeChances() + h.level(Upgrade.SECOND_CHANCE) - h.chancesUsed));
			cmd.sound(h.name, "item.totem.use", 1);
			return false;
		}
		h.deaths++;
		h.state = mode == Mode.COOP ? Hero.State.DOWN : Hero.State.OUT;
		h.downAt = p.position();
		h.downUntil = now + DOWN_TIME;
		h.backAt = now + 200;
		h.revive = 0;
		later(1, () -> fallen(r, h));
		return false;
	}

	private void fallen(Run r, Hero h) {
		if (hero(h.id) == null || r.stage != Run.Stage.ROOM) return;
		if (mode == Mode.RACE) {
			cmd.run("gamemode spectator %s", h.name);
			cmd.title(h.name, "red", "Ты погиб", "Этаж начнётся заново");
			say("red", h.name + " погиб на этаже " + (r.floor + 1));
			return;
		}
		// Над лавой или водой поднять нельзя, поэтому кладём у входа.
		if (!tower.level.getBlockState(BlockPos.containing(h.downAt.x, h.downAt.y, h.downAt.z)).getFluidState().isEmpty()
				|| tower.level.getBlockState(BlockPos.containing(h.downAt.x, h.downAt.y - 0.6, h.downAt.z)).isAir()) h.downAt = r.room.entry();
		if (r.playing().isEmpty()) {
			lose(r);
			return;
		}
		cmd.title(h.name, "red", "Ты упал", "Друг может поднять тебя");
		for (Hero f : r.playing()) cmd.title(f.name, "red", h.name + " упал!", "Постой рядом 3 секунды");
	}

	/** Урон от ловушек с учётом сложности. */
	void hurt(Hero h, float amount) {
		ServerPlayer p = player(h);
		if (p == null || !h.playing()) return;
		boolean before = ownDamage;
		ownDamage = true;
		try {
			p.hurtServer(tower.level, tower.level.damageSources().magic(), (float) (amount * difficulty.damage));
		} finally {
			ownDamage = before;
		}
	}

	// ---------- Блоки ----------

	boolean canBreak(Player p, Level level, BlockPos pos) {
		return !active() || hero(p.getUUID()) == null && (level != tower.level || !tower.contains(pos));
	}

	/** Возвращает true, если блок относится к испытанию или игрок в башне. */
	boolean useBlock(ServerPlayer p, BlockPos pos) {
		Hero h = hero(p.getUUID());
		Run r = runOf(p.getUUID());
		if (h == null || r.stage != Run.Stage.ROOM || !h.playing()) return false;
		r.room.use(h, pos);
		return true;
	}

	// ---------- Помощники ----------

	Entity spawn(String type, Vec3 at, String nbt) {
		UUID id = UUID.randomUUID();
		long a = id.getMostSignificantBits();
		long b = id.getLeastSignificantBits();
		cmd.run(String.format(Locale.ROOT, "execute in minecraft:overworld run summon minecraft:%s %.3f %.3f %.3f {Tags:[\"trialtower\"],UUID:[I;%d,%d,%d,%d],",
				type, at.x, at.y, at.z, (int) (a >> 32), (int) a, (int) (b >> 32), (int) b) + nbt + "}");
		return tower.level.getEntity(id);
	}

	void soundAt(Vec3 at, String sound, double pitch) {
		cmd.run("execute in minecraft:overworld positioned %.2f %.2f %.2f run playsound minecraft:%s master @a[distance=..20] ~ ~ ~ 1 %.2f", at.x, at.y, at.z, sound, pitch);
	}

	void boom(Vec3 at) {
		cmd.run("execute in minecraft:overworld run particle minecraft:explosion %.2f %.2f %.2f 0.6 0.2 0.6 0 4", at.x, at.y + 0.4, at.z);
		soundAt(at, "entity.generic.explode", 1.5);
	}

	/** Молния только для вида. */
	void bolt(Vec3 at) {
		LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(tower.level, EntitySpawnReason.COMMAND);
		if (bolt == null) return;
		bolt.setPos(at.x, at.y, at.z);
		bolt.setVisualOnly(true);
		tower.level.addFreshEntity(bolt);
	}

	void push(ServerPlayer p, Vec3 speed) {
		p.setDeltaMovement(speed);
		p.connection.send(new ClientboundSetEntityMotionPacket(p));
	}

	void later(int ticks, Runnable action) {
		tasks.add(new Later(now + ticks, action));
	}

	void say(String color, String text) {
		for (Run r : runs) for (Hero h : r.heroes) cmd.tell(h.name, color, text);
	}

	static String time(int ticks) {
		int s = Math.max(0, ticks) / 20;
		return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
	}

	// ---------- Автотест ----------

	void botMove(Hero h, Vec3 to) {
		ServerPlayer p = player(h);
		p.teleportTo(to.x, to.y, to.z);
		p.setOnGround(true);
	}

	void botHit(Hero h, LivingEntity m, float amount) {
		m.setInvulnerableTime(0);
		m.hurtServer(tower.level, tower.level.damageSources().playerAttack(player(h)), amount);
	}
}
