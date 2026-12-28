package dev.diyor.luckyrace;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.*;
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
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;

class SelfTest {
	static int bad;
	static Set<String> seen = new TreeSet<>();
	static MinecraftServer s;
	static List<ServerPlayer> bots = new ArrayList<>();
	static int round = -1, ticks, wait;
	static Game g = LuckyRace.GAME;
	static Game.Phase last = Game.Phase.IDLE;
	static final int ROUNDS = 24;
	static Map<String, Integer> stats = new TreeMap<>();
	static void check(boolean ok, String what) { if (!ok) bad++; if (!ok || seen.add(what)) System.out.println("SELFTEST " + (ok ? "ok   " : "FAIL ") + what); }
	static void fail(Throwable t) { bad++; System.out.println("SELFTEST FAIL exception " + t); int n = 0; for (var e : t.getStackTrace()) if (n++ < 14) System.out.println("SELFTEST   at " + e); }

	static void commandRun(MinecraftServer sv, String c) {
		var p = sv.getCommands().getDispatcher().parse(c, sv.createCommandSourceStack());
		if (p.getReader().canRead() || !p.getExceptions().isEmpty()) check(false, "cmd " + c + " => " + p.getExceptions().values() + " rest=" + p.getReader().getRemaining());
		var m = java.util.regex.Pattern.compile("playsound minecraft:([a-z_.]+)").matcher(c);
		if (m.find()) check(BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.withDefaultNamespace(m.group(1))), "sound " + m.group(1));
	}
	static void block(String n) { if (!BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(n))) check(false, "block " + n); }

	static void begin(MinecraftServer sv) {
		s = sv;
		try { tracks(); } catch (Throwable t) { fail(t); }
		commandRun(s, "tick sprint 10000000");
		s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "tick sprint 10000000");
		ServerTickEvents.END_SERVER_TICK.register(x -> { try { tick(); } catch (Throwable t) { fail(t); done(); } });
	}
	static void done() { if (round < 1000) { System.out.println("SELFTEST stats " + stats); System.out.println("SELFTEST DONE bad=" + bad); } round = 1000; s.halt(false); }

	static void tracks() {
		var lvl = s.overworld();
		for (int k = 0; k < 40; k++) {
			Track t = new Track(lvl, 5, -7, 2);
			t.build(new Random(k));
			check(t.lucky.size() == 2 * 26, "lucky count " + t.lucky.size());
			for (var e : t.lucky.keySet()) if (lvl.getBlockState(e).isAir()) check(false, "missing lucky " + e);
			int gap = 0, worst = 0, at = 0;
			for (int z = t.z; z <= t.z + Track.FINISH + 7; z++) {
				boolean solid = false;
				for (int dx = -3; dx <= 3; dx++) for (int y = Track.Y - 1; y <= Track.Y + 1; y++) {
					var st = lvl.getBlockState(new BlockPos(t.laneX(0) + dx, y, z));
					if (!st.isAir()) solid = true;
				}
				gap = solid ? 0 : gap + 1;
				if (gap > worst) { worst = gap; at = z; }
			}
			check(worst <= 4, "max gap " + worst);
			for (int w = 0; w < Track.WALLS; w++) for (int sd : new int[] {-2, 2}) {
				BlockPos c = BlockPos.containing(t.checkpointX(0, w, sd), Track.Y, t.wallZ(w) + 1.5);
				check(!lvl.getBlockState(c).isAir() && lvl.getBlockState(c).getFluidState().isEmpty() && lvl.getBlockState(c.above()).isAir() && lvl.getBlockState(c.above(2)).isAir(), "checkpoint safe");
			}
			if (k < 15) {
				Arena a = new Arena(g, t, Arena.Kind.values()[k % 5], new Random(k)); a.build();
				for (int n = 1; n <= 4; n++) for (int i = 0; i < n; i++) {
					Vec3 v = a.spawn(i, n);
					BlockPos b = BlockPos.containing(v.x, v.y, v.z);
					check(!lvl.getBlockState(b.below()).isAir() && lvl.getBlockState(b).isAir() && lvl.getBlockState(b.above()).isAir(), "spawn safe " + a.kind);
				}
				BlockPos b = BlockPos.containing(a.center().x, a.center().y, a.center().z);
				check(!lvl.getBlockState(b.below()).isAir() && lvl.getBlockState(b).isAir(), "center safe " + a.kind);
			}
			t.clear();
			check(t.isFree(), "cleared");
		}
	}

	static ServerPlayer bot(String name) {
		GameProfile gp = new GameProfile(UUID.nameUUIDFromBytes((name + round).getBytes()), name);
		ServerPlayer p = new ServerPlayer(s, s.overworld(), gp, ClientInformation.createDefault());
		Connection c = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(c);
		s.getPlayerList().placeNewPlayer(c, p, CommonListenerCookie.createInitial(gp, false));
		return p;
	}

	static void tick() throws Exception {
		if (round >= 1000) return;
		if (g.phase() == Game.Phase.IDLE) {
			if (last != Game.Phase.IDLE) after();
			last = Game.Phase.IDLE;
			if (wait-- > 0) { if (wait == 2) leftovers(); return; }
			if (++round >= ROUNDS) { done(); return; }
			for (var b : List.copyOf(s.getPlayerList().getPlayers())) s.getPlayerList().remove(b);
			bots.clear();
			int n = round == 0 ? 1 : 2 + round % 3;
			for (int i = 0; i < n; i++) {
				ServerPlayer b = bot("Bot" + i);
				b.getInventory().clearContent();
				b.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 17));
				b.getInventory().setItem(38, new ItemStack(Items.IRON_CHESTPLATE));
				b.getInventory().setItem(40, new ItemStack(Items.SHIELD));
				b.setHealth(13);
				bots.add(b);
				g.join(b);
			}
			ticks = 0;
			g.start(bots.get(0));
			check(g.phase() == Game.Phase.COUNTDOWN, "race starts");
			if (g.phase() == Game.Phase.IDLE) { done(); return; }
		}
		ticks++;
		if (ticks > 20000) { check(false, "round stuck in " + g.phase()); done(); return; }
		if (g.phase() != last) { last = g.phase(); stats.merge("phase " + last, 1, Integer::sum);
			if (last == Game.Phase.PREPARE) { /* force arena variety happens by random */ }
			if (last == Game.Phase.BATTLE) for (Racer r : g.racers()) { ServerPlayer p = g.player(r); int items = 0; for (int i = 0; i < 43; i++) if (!p.getInventory().getItem(i).isEmpty()) items++; check(items >= 2, "bot has loot for battle"); } }
		if (bots.size() >= 3 && ticks == 400 && g.racers().size() >= 3) {
			ServerPlayer q = bots.get(1);
			if (round % 3 == 1) { g.playerLeft(q); check(g.racers().size() == bots.size() - 1, "quit removes racer"); g.playerJoined(q); same(q, "items after rejoin"); }
			else { g.leave(q); same(q, "items after leave"); }
		}
		if (round == 7 && ticks == 900) { g.stop(bots.get(0)); check(g.phase() == Game.Phase.IDLE, "stop works"); return; }
		Random rnd = new Random(round * 100000L + ticks);
		for (Racer r : List.copyOf(g.racers())) {
			ServerPlayer p = g.player(r);
			if (p == null) { check(false, "bot disconnected"); continue; }
			p.setOnGround(true);
			if (g.phase() == Game.Phase.RACE && ticks % 7 == 0) race(r, p, rnd);
			if ((g.phase() == Game.Phase.RACE && ticks % 23 == 0 || g.phase() == Game.Phase.BATTLE && ticks % 9 == 0) && r.alive) {
				Power pw = Power.values()[rnd.nextInt(Power.values().length)];
				Racer rival = g.rival(r);
				if (rival != null) {
					Vec3 d = g.player(rival).getEyePosition().subtract(p.getEyePosition());
					p.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z))); p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
					if (g.phase() == Game.Phase.BATTLE && rnd.nextInt(4) == 0) g.powers.melee(r, p, g.player(rival), rnd.nextBoolean() ? Power.CASINO_SWORD : Power.VAMPIRE_SCYTHE);
				}
				if (rnd.nextInt(5) == 0) p.getInventory().setItem(40, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("luckyrace", rnd.nextBoolean() ? "thunder_hammer" : "surprise_bow"))));
				if (g.usePower(p, pw)) stats.merge("use " + pw.id, 1, Integer::sum);
			}
			if (g.phase() == Game.Phase.RACE && ticks % 61 == 0) g.pranks.play(r, (ticks / 61 + round) % Pranks.COUNT);
		}
		if (g.phase() == Game.Phase.RACE && ticks % 170 == 0) g.event((ticks / 170 + round) % 6);
	}

	static void race(Racer r, ServerPlayer p, Random rnd) throws Exception {
		if (r.place > 0) return;
		var f = Game.class.getDeclaredField("track"); f.setAccessible(true);
		Track t = (Track) f.get(g);
		if (r.passed >= Track.WALLS) { p.teleportTo(t.laneX(r.lane) + 0.5, Track.Y + 1, t.z + Track.FINISH + 2.5); return; }
		if (rnd.nextInt(25) == 0) { p.teleportTo(p.getX(), Track.Y - 9, p.getZ()); return; }
		if (!t.cleared(r.lane, r.passed)) {
			BlockPos pick = null;
			for (var e : t.lucky.entrySet()) if (e.getValue().lane() == r.lane && e.getValue().wall() == r.passed && (pick == null || rnd.nextBoolean())) pick = e.getKey();
			check(pick != null, "wall has lucky");
			if (pick == null) return;
			p.teleportTo(pick.getX() + 0.5, Track.Y + 1, pick.getZ() - 0.5);
			check(p.gameMode.destroyBlock(pick), "bot breaks lucky");
			check(!t.lucky.containsKey(pick), "lucky counted");
		} else {
			p.teleportTo(t.checkpointX(r.lane, r.passed, r.side == 0 ? (rnd.nextBoolean() ? 2 : -2) : r.side), Track.Y + 1, t.wallZ(r.passed) + 1.5);
			p.setOnGround(true);
		}
	}

	static void same(ServerPlayer b, String what) {
		var inv = b.getInventory(); int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) n++;
		check(n == 3 && inv.getItem(3).getCount() == 17 && b.getY() < 200, what);
	}

	static void leftovers() {
		Map<String, Integer> m = new TreeMap<>();
		for (var e : s.overworld().getAllEntities()) {
			String type = e.getType().toString() + " " + e.getName().getString();
			if (!(e instanceof ServerPlayer) && (e.getY() > 150 || type.contains("item") || type.contains("tnt") || type.contains("mannequin") || type.contains("experience")))
				m.merge(type + (e.getY() > 150 ? " sky" : " ground"), 1, Integer::sum);
		}
		m.keySet().removeIf(k -> k.endsWith("ground") && !k.matches(".*(luckyrace|Iron|Diamond|Gold|Chain|Netherite|Bow|Arrow|Trident|Totem|Beef|Snowball|Wind Charge|Pearl|Hook|Cannon|Clock|Rocket|Bridge|Jar|Banana|Bubble|Magnet|Hammer|Sword|Scythe|Boomerang|Staff|Glove|Shield|Grenade|Boots|tnt|mannequin|experience|display).*"));
		check(m.isEmpty(), "no game leftovers " + m);
	}

	static void after() {
		stats.merge("games", 1, Integer::sum);
		for (ServerPlayer b : bots) {
			if (s.getPlayerList().getPlayer(b.getUUID()) != b) { check(false, "bot replaced"); continue; }
			var inv = b.getInventory(); int n = 0;
			for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) n++;
			check(n == 3 && inv.getItem(3).getCount() == 17 && inv.getItem(3).is(Items.DIAMOND) && inv.getItem(38).is(Items.IRON_CHESTPLATE) && inv.getItem(40).is(Items.SHIELD), "items restored exactly");
			check(b.gameMode.getGameModeForPlayer().getName().equals("survival"), "mode restored " + b.gameMode.getGameModeForPlayer());
			check(b.getY() < 200, "player back on ground");
			check(Math.abs(b.getMaxHealth() - 20) < 0.01 && Math.abs(b.getScale() - 1) < 0.01, "buffs removed");
			check(b.getActiveEffects().isEmpty(), "effects removed " + b.getActiveEffects());
		}
		Track t = new Track(s.overworld(), bots.get(0).blockPosition().getX(), bots.get(0).blockPosition().getZ(), 4);
		check(t.isFree(), "sky clean after game");
		wait = 45;
	}
}
