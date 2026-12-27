package dev.diyor.luckyrace;

import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.*;

class SelfTest {
	static int bad;
	static void check(boolean ok, String what) { if (!ok) bad++; System.out.println("SELFTEST " + (ok ? "ok   " : "FAIL ") + what); }

	static void run(MinecraftServer s) {
		try { body(s); } catch (Throwable t) { bad++; System.out.println("SELFTEST FAIL exception " + t); t.printStackTrace(); }
		System.out.println("SELFTEST DONE bad=" + bad);
		s.halt(false);
	}

	static void cmd(MinecraftServer s, String c) {
		var p = s.getCommands().getDispatcher().parse(c, s.createCommandSourceStack());
		boolean ok = !p.getReader().canRead() && p.getExceptions().isEmpty();
		check(ok, "cmd " + c + (ok ? "" : "  => rest=" + p.getReader().getRemaining() + " ex=" + p.getExceptions().values()));
	}

	static void body(MinecraftServer s) throws Exception {
		var lvl = s.overworld();
		for (int round = 0; round < 6; round++) {
			Track t = new Track(lvl, 5, -7, 4);
			check(t.isFree(), "sky free");
			t.build(new Random(round));
			check(t.lucky.size() == 100, "lucky blocks " + t.lucky.size());
			for (var e : t.lucky.keySet()) if (lvl.getBlockState(e).isAir()) check(false, "missing lucky " + e);
			// Проходимость: прыжок не дальше 3 блоков, твёрдый пол
			for (int lane = 0; lane < 4; lane++) {
				int last = t.z, gap = 0, worst = 0;
				for (int z = t.z; z <= t.z + Track.FINISH + 7; z++) {
					boolean solid = false;
					for (int dx = -2; dx <= 2; dx++) for (int dy = 0; dy <= 1; dy++) {
						var st = lvl.getBlockState(new BlockPos(t.laneX(lane) + dx, Track.Y + dy, z));
						if (!st.isAir() && st.getFluidState().isEmpty()) solid = true;
					}
					gap = solid ? 0 : gap + 1; worst = Math.max(worst, gap);
				}
				check(worst <= 3, "lane " + lane + " max gap " + worst);
			}
			for (int w = 0; w < Track.WALLS; w++) {
				BlockPos p = new BlockPos(t.laneX(1), Track.Y + 1, t.wallZ(w));
				boolean two = t.left[1][w] == 2;
				boolean first = t.breakLucky(p);
				if (first == two) check(false, "wall logic " + w);
				if (two && !t.breakLucky(p.above())) check(false, "wall logic top " + w);
				if (!lvl.getBlockState(p.above()).isAir() && !two) check(false, "barrier stays " + w);
			}
			for (int r = Track.RADIUS; r > 5; r--) t.ring(r, "air");
			t.clear();
			check(t.isFree(), "cleared");
		}
		FakePlayer fp = FakePlayer.get(lvl);
		var inv = fp.getInventory();
		inv.setItem(3, new ItemStack(Items.DIAMOND, 17));
		inv.setItem(38, new ItemStack(Items.IRON_CHESTPLATE));
		inv.setItem(40, new ItemStack(Items.SHIELD));
		Saves sv = new Saves(s);
		sv.save(fp); inv.clearContent();
		check(sv.has(fp), "save file");
		sv.restore(fp, new Cmd(s));
		check(inv.getItem(3).getCount() == 17 && inv.getItem(38).is(Items.IRON_CHESTPLATE) && inv.getItem(40).is(Items.SHIELD), "inventory restored");
		check(!sv.has(fp), "file removed after restore");
		sv.saveArena(1, 2, 3); check(Arrays.equals(sv.loadArena(), new int[] {1, 2, 3}), "arena file"); sv.deleteArena(); check(sv.loadArena() == null, "no arena file");

		Path src = Path.of(System.getProperty("luckyrace.src"));
		StringBuilder all = new StringBuilder();
		for (String f : new String[] {"Game", "Loot", "Pranks", "Powers", "Track"}) all.append(Files.readString(src.resolve(f + ".java")));
		Matcher m = Pattern.compile("cmd\\.sound\\([^\"]*?\"([a-z_.]+)\"").matcher(all);
		Set<String> sounds = new TreeSet<>(List.of("entity.generic.explode"));
		while (m.find()) sounds.add(m.group(1));
		for (String x : sounds) check(BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.withDefaultNamespace(x)), "sound " + x);
		m = Pattern.compile("\"([a-z]+(?:_[a-z]+)*)\"").matcher(Files.readString(src.resolve("Track.java")));
		Set<String> blocks = new TreeSet<>(List.of("glass", "cobweb", "light_blue_stained_glass", "red_concrete"));
		while (m.find()) blocks.add(m.group(1));
		for (String x : blocks) check(BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(x)), "block " + x);

		String P = "Tester";
		for (String field : new String[] {"BOOTS"}) { Field f = Loot.class.getDeclaredField(field); f.setAccessible(true); cmd(s, "give " + P + " " + f.get(null) + " 1"); }
		for (String field : new String[] {"VANILLA_WEAPONS", "ARMOR"}) { Field f = Loot.class.getDeclaredField(field); f.setAccessible(true); for (String x : (String[]) f.get(null)) cmd(s, "give " + P + " " + x + " 1"); }
		Field f = Loot.class.getDeclaredField("SUPPLIES"); f.setAccessible(true); for (String x : (String[]) f.get(null)) cmd(s, "give " + P + " " + x);
		for (Power p : Power.values()) cmd(s, "give " + P + " luckyrace:" + p.id + " " + p.charges);
		for (String c : new String[] {
			"tellraw P {\"text\":\"a \\\"b\\\"\",\"color\":\"dark_red\"}", "title P actionbar {\"text\":\"x\"}", "title P times 5 30 10",
			"title P subtitle {\"text\":\"\"}", "title P title {\"text\":\"x\",\"color\":\"gold\"}",
			"execute at P run playsound minecraft:ui.toast.challenge_complete master @a[distance=..24] ~ ~ ~ 1 1.00",
			"execute in minecraft:overworld run tp P 1.000 2.000 -3.000 0.00 10.00", "gamemode survival P", "gamemode spectator P", "effect clear P",
			"attribute P minecraft:safe_fall_distance modifier add luckyrace:fall 200 add_value", "attribute P minecraft:safe_fall_distance modifier remove luckyrace:fall",
			"attribute P minecraft:max_health modifier add luckyrace:winner 6 add_value", "attribute P minecraft:scale modifier add luckyrace:tiny -0.6 add_multiplied_base",
			"effect give P minecraft:slowness 2 6", "effect give P minecraft:mining_fatigue 2 2", "effect give P minecraft:blindness 5 0", "effect give P minecraft:saturation 1 9",
			"damage P 1 minecraft:out_of_world",
			"execute at P run particle minecraft:cloud ~ ~3 ~ 0.6 0.1 0.6 0 12", "execute at P run particle minecraft:falling_water ~ ~2.7 ~ 0.5 0.1 0.5 0 15",
			"execute at P run particle minecraft:explosion ~ ~0.3 ~ 2 0.2 2 0 12", "execute at P run particle minecraft:snowflake ~ ~1 ~ 0.4 0.8 0.4 0.02 60", "execute at P run particle minecraft:heart ~ ~2 ~ 0.3 0.2 0.3 0 3",
			"execute in minecraft:overworld positioned 1.00 2.00 3.00 run playsound minecraft:entity.generic.explode master @a[distance=..32] ~ ~ ~ 1 1.4",
			"execute in minecraft:overworld run kill @e[type=!player,x=1,y=2,z=-3,dx=4,dy=5,dz=6]",
			"execute at P run summon zombie ~ ~ ~1 {IsBaby:1b,Health:4f,PersistenceRequired:1b}",
			"execute at P run summon falling_block ~ ~7 ~ {BlockState:{Name:\"minecraft:anvil\"},Time:1,HurtEntities:1b,FallHurtAmount:1.0f,FallHurtMax:4,DropItem:0b,CancelDrop:1b}"})
			cmd(s, c.replaceAll("\\bP\\b", P));
	}
}
