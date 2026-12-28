package dev.diyor.tower;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Автотест: боты проходят башню на настоящем сервере. Включается только с -Dtrialtower.selftest=true. */
final class SelfTest {
	private static final int ROUNDS = 16;
	private static final Game GAME = TowerMod.GAME;
	private static final Set<String> SEEN = new TreeSet<>();
	private static final Map<String, Integer> STATS = new TreeMap<>();
	private static final List<ServerPlayer> BOTS = new ArrayList<>();
	private static final List<EmbeddedChannel> CHANNELS = new ArrayList<>();
	private static final Set<Room> PATHS = new HashSet<>();
	private static MinecraftServer server;
	private static int bad;
	private static int round = -1;
	private static int ticks;
	private static int wait = 20;
	private static boolean was;
	private static boolean finished;

	private SelfTest() {}

	private static volatile long beat = System.currentTimeMillis();

	private static int beats;

	private static String state() {
		StringBuilder b = new StringBuilder();
		for (Run r : List.copyOf(GAME.runs())) b.append(r.stage).append(' ').append(r.floor + 1).append(' ').append(r.room == null ? "" : r.room.goal()).append(" t=").append(r.room == null ? 0 : r.room.t).append(" mobs=").append(r.mobs().size()).append("; ");
		return b.toString();
	}

	/** Если сервер завис, показывает место и завершает тест. */
	private static void watchdog(Thread main) {
		Thread t = new Thread(() -> {
			while (true) {
				try {
					Thread.sleep(2000);
				} catch (InterruptedException e) {
					return;
				}
				if (++beats % 10 == 0) System.out.println("SELFTEST progress round " + round + " ticks " + ticks + " mode " + GAME.mode + " " + state());
				if (finished || System.currentTimeMillis() - beat < 25000) continue;
				System.out.println("SELFTEST FAIL hang, round " + round + " ticks " + ticks + " bots " + server.getPlayerList().getPlayers().size() + " active " + GAME.active());
				for (Run r : GAME.runs()) System.out.println("SELFTEST   run " + r.stage + " floor " + r.floor + " " + r.plan().get(Math.max(0, r.floor)) + " heroes " + r.heroes.size());
				for (StackTraceElement e : main.getStackTrace()) System.out.println("SELFTEST   at " + e);
				Runtime.getRuntime().halt(3);
			}
		});
		t.setDaemon(true);
		t.start();
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(s -> {
			server = s;
			beat = System.currentTimeMillis();
			watchdog(Thread.currentThread());
			Cmd.spy = SelfTest::command;
			s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "tick sprint 10000000");
		});
		ServerTickEvents.END_SERVER_TICK.register(s -> {
			beat = System.currentTimeMillis();
			for (EmbeddedChannel c : CHANNELS) c.releaseOutbound();
			if (finished) return;
			try {
				tick();
			} catch (Throwable t) {
				check(false, "exception " + t);
				int n = 0;
				for (StackTraceElement e : t.getStackTrace()) if (n++ < 14) System.out.println("SELFTEST   at " + e);
				done();
			}
		});
	}

	private static void check(boolean ok, String what) {
		if (!ok) bad++;
		if (SEEN.add(ok + what)) System.out.println("SELFTEST " + (ok ? "ok   " : "FAIL ") + what);
	}

	private static void command(MinecraftServer s, String c) {
		var p = s.getCommands().getDispatcher().parse(c, s.createCommandSourceStack());
		if (p.getReader().canRead() || !p.getExceptions().isEmpty()) check(false, "cmd " + c.replaceAll("[0-9.,-]{6,}", "#") + " => " + p.getExceptions().values() + " rest=" + p.getReader().getRemaining());
		var m = java.util.regex.Pattern.compile("playsound minecraft:([a-z_.]+)").matcher(c);
		if (m.find()) check(BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.withDefaultNamespace(m.group(1))), "sound " + m.group(1));
	}

	private static void done() {
		finished = true;
		for (RoomType t : RoomType.values()) check(STATS.containsKey("passed " + t), "room passed " + t);
		System.out.println("SELFTEST stats " + STATS);
		System.out.println("SELFTEST DONE bad=" + bad);
		server.halt(false);
	}

	private static ServerPlayer bot(String name) {
		GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name);
		ServerPlayer p = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
		Connection c = new Connection(PacketFlow.SERVERBOUND);
		CHANNELS.add(new EmbeddedChannel(c));
		server.getPlayerList().placeNewPlayer(c, p, CommonListenerCookie.createInitial(profile, false));
		return p;
	}

	private static void begin() {
		for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) server.getPlayerList().remove(p);
		BOTS.clear();
		CHANNELS.clear();
		int count = round == 0 ? 1 : 2 + round % 3;
		for (int i = 0; i < count; i++) {
			ServerPlayer p = bot("Bot" + round + "x" + i);
			p.getInventory().clearContent();
			p.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 17));
			p.getInventory().setItem(38, new ItemStack(Items.IRON_CHESTPLATE));
			p.getInventory().setItem(40, new ItemStack(Items.SHIELD));
			p.setHealth(13);
			BOTS.add(p);
			GAME.join(p);
		}
		GAME.setDifficulty(BOTS.get(0), Difficulty.values()[round / 2 % 4]);
		GAME.start(BOTS.get(0), round % 2 == 0 ? Game.Mode.COOP : Game.Mode.RACE, round * 7919L);
		check(GAME.active(), "run starts");
		ticks = 0;
		was = true;
		if (!GAME.active()) done();
	}

	private static void tick() {
		if (!GAME.active()) {
			if (was) after();
			was = false;
			if (wait-- > 0) {
				if (wait == 1 && round >= 0) leftovers();
				return;
			}
			if (++round >= ROUNDS) done();
			else begin();
			return;
		}
		ticks++;
		if (ticks > 60000) {
			check(false, "run too long " + state());
			GAME.finish();
			return;
		}
		Random random = new Random(round * 1000003L + ticks);
		if (round == 5 && ticks == 700) {
			ServerPlayer q = BOTS.get(1);
			GAME.playerLeft(q);
			GAME.playerJoined(q);
			same(q, "items after rejoin");
		}
		if (round == 4 && ticks == 700) {
			ServerPlayer q = BOTS.get(1);
			GAME.leave(q);
			same(q, "items after leave");
		}
		if (round == 7 && ticks == 900) {
			GAME.stop(BOTS.get(0));
			check(!GAME.active(), "stop works");
			return;
		}
		for (Run r : List.copyOf(GAME.runs())) {
			if (r.stage == Run.Stage.CARDS && ticks % 15 == 0) for (Hero h : List.copyOf(r.heroes)) {
				check(h.cards.isEmpty() || h.cards.size() >= 3, "three cards");
				if (!h.cards.isEmpty()) {
					int i = random.nextInt(h.cards.size());
					count("card " + h.cards.get(i));
					GAME.pick(GAME.player(h), i);
				}
			}
			if (r.stage != Run.Stage.ROOM) continue;
			if (PATHS.add(r.room)) inspect(r);
			if (r.room.t > 6000) {
				check(false, "stuck in " + r.plan().get(r.floor) + ": " + r.room.goal());
				GAME.finish();
				return;
			}
			if (ticks % 6 != r.index) continue;
			for (Hero h : List.copyOf(r.playing())) {
				Hero fallen = null;
				for (Hero f : r.heroes) if (f.state == Hero.State.DOWN) fallen = f;
				if (fallen != null && random.nextInt(4) > 0) {
					GAME.botMove(h, fallen.downAt);
					count("reviving");
					continue;
				}
				if (r.stage != Run.Stage.ROOM || r.room.done) break;
				GAME.player(h).heal(3);
				r.room.demo(h);
				if (random.nextInt(900) == 0) {
					h.safeUntil = 0;
					GAME.hurt(h, 5000);
					count("deaths");
				}
				if (GAME.mode == Game.Mode.RACE && random.nextInt(150) == 0 && GAME.sabotage(GAME.player(h))) count("sabotage");
			}
			if (r.room.done || r.stage != Run.Stage.ROOM) count("tick done");
		}
		if (ticks % 5 == 0) for (Run r : GAME.runs()) if (r.stage == Run.Stage.CARDS || r.stage == Run.Stage.WON) STATS.putIfAbsent("passed " + r.plan().get(r.floor), 1);
	}

	/** Проверки постройки: вход свободен, прыжки паркура возможны. */
	private static void inspect(Run r) {
		RoomType type = r.plan().get(r.floor);
		count("entered " + type);
		Vec3 e = r.room.entry();
		BlockPos b = BlockPos.containing(e.x, e.y, e.z);
		var level = server.overworld();
		check(!level.getBlockState(b.below()).isAir() && level.getBlockState(b).isAir() && level.getBlockState(b.above()).isAir(), "entry safe " + type);
		if (r.room instanceof PuzzleRooms.Parkour p) for (int i = 1; i < p.path.size(); i++) {
			int[] a = p.path.get(i - 1), c = p.path.get(i);
			int gapX = Math.abs(a[0] - c[0]) - 1 - a[3] - c[3], gapZ = Math.abs(a[2] - c[2]) - 1 - a[3] - c[3];
			double gap = Math.hypot(Math.max(0, gapX), Math.max(0, gapZ));
			check(gap <= 2.3 && c[1] - a[1] <= 1, "parkour jump possible" + (gap <= 2.3 && c[1] - a[1] <= 1 ? "" : " gap " + gap + " up " + (c[1] - a[1])));
			check(!level.getBlockState(r.pos(c[0], c[1], c[2])).isAir() && level.getBlockState(r.pos(c[0], c[1] + 1, c[2])).isAir(), "parkour block present");
		}
	}

	private static void count(String key) {
		STATS.merge(key, 1, Integer::sum);
	}

	private static void same(ServerPlayer p, String what) {
		var inv = p.getInventory();
		int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) n++;
		check(n == 3 && inv.getItem(3).is(Items.DIAMOND) && inv.getItem(3).getCount() == 17 && inv.getItem(38).is(Items.IRON_CHESTPLATE)
				&& inv.getItem(40).is(Items.SHIELD) && p.getY() < 180, what);
	}

	private static void leftovers() {
		Map<String, Integer> left = new TreeMap<>();
		for (var e : server.overworld().getAllEntities()) if (!(e instanceof ServerPlayer) && e.getY() >= Tower.BASE) left.merge(e.getType().toString(), 1, Integer::sum);
		check(left.isEmpty(), "no leftovers " + left);
	}

	private static void after() {
		count("runs");
		for (ServerPlayer p : BOTS) {
			same(p, "items restored exactly");
			check(p.gameMode.getGameModeForPlayer().getName().equals("survival"), "game mode restored");
			check(Math.abs(p.getMaxHealth() - 20) < 0.01 && p.getActiveEffects().isEmpty(), "buffs removed");
		}
		BlockPos at = BOTS.get(0).blockPosition();
		check(new Tower(server.overworld(), at.getX(), at.getZ(), 4).isFree(), "sky clean");
		wait = 50;
	}
}
