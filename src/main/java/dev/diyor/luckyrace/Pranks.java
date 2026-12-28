package dev.diyor.luckyrace;

import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Пакости из блоков удачи. */
final class Pranks {
	static final int COUNT = 15;
	private final Game game;
	private final Random random;

	Pranks(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	void random(Racer r) {
		Racer rival = r.magnet ? game.rival(r) : null;
		if (rival != null) {
			r.magnet = false;
			game.cmd.tell(r.name, "light_purple", "Магнит сработал: пакость досталась " + rival.name + "!");
			game.cmd.tell(rival.name, "light_purple", r.name + " отправил тебе свою пакость!");
			play(rival, random.nextInt(COUNT));
		} else {
			play(r, random.nextInt(COUNT));
		}
	}

	void play(Racer r, int number) {
		ServerPlayer p = game.player(r);
		if (p == null) return;
		String text = switch (number) {
			case 0 -> anvils(r);
			case 1 -> zombies(r);
			case 2 -> cage(p);
			case 3 -> webs(p);
			case 4 -> launch(p);
			case 5 -> shuffle(p);
			case 6 -> darkness(r);
			case 7 -> tiny(r);
			case 8 -> chicken(r);
			case 9 -> tnt(r);
			case 10 -> lightning(r);
			case 11 -> ground(p, "blue_ice", "Ой, скользко!");
			case 12 -> ground(p, "honey_block", "Липкий мёд");
			case 13 -> swap(r);
			default -> villagers(r);
		};
		game.cmd.title(r.name, "red", "Пакость!", text);
		game.cmd.sound(r.name, "entity.witch.celebrate", 1);
		game.progress(r, Task.UNLUCKY);
	}

	private String anvils(Racer r) {
		for (String offset : new String[] {"~ ~7 ~", "~1 ~9 ~", "~-1 ~11 ~", "~ ~13 ~1"})
			game.cmd.run("execute at " + r.name + " run summon falling_block " + offset
					+ " {BlockState:{Name:\"minecraft:anvil\"},Time:1,HurtEntities:1b,FallHurtAmount:1.0f,FallHurtMax:4,DropItem:0b,CancelDrop:1b}");
		return "Берегись, наковальни!";
	}

	private String zombies(Racer r) {
		for (int i = 0; i < 3; i++)
			game.cmd.run("execute at " + r.name + " run summon zombie ~ ~ ~1 {IsBaby:1b,Health:4f,PersistenceRequired:1b}");
		return "Отряд мини-зомби";
	}

	private String cage(ServerPlayer p) {
		BlockPos c = p.blockPosition();
		int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		for (int[] d : around)
			for (int h = 0; h < 2; h++) game.temp(c.offset(d[0], h, d[1]), "glass", 60);
		game.temp(c.offset(0, 2, 0), "glass", 60);
		return "Посиди три секунды";
	}

	private String webs(ServerPlayer p) {
		BlockPos c = p.blockPosition();
		game.temp(c, "cobweb", 70);
		game.temp(c.above(), "cobweb", 70);
		return "Ты влип";
	}

	private String launch(ServerPlayer p) {
		game.push(p, new Vec3(0, 1.3, 0));
		return "Полетели!";
	}

	private String shuffle(ServerPlayer p) {
		Inventory inventory = p.getInventory();
		for (int i = 35; i > 0; i--) {
			int j = random.nextInt(i + 1);
			ItemStack a = inventory.getItem(i).copy();
			ItemStack b = inventory.getItem(j).copy();
			inventory.setItem(i, b);
			inventory.setItem(j, a);
		}
		return "Всё в инвентаре перемешалось";
	}

	private String darkness(Racer r) {
		game.cmd.effect(r.name, "blindness", 5, 0);
		return "Кто выключил свет?";
	}

	private String tiny(Racer r) {
		game.cmd.run("attribute %s minecraft:scale modifier add luckyrace:tiny -0.6 add_multiplied_base", r.name);
		game.later(200, () -> game.cmd.run("attribute %s minecraft:scale modifier remove luckyrace:tiny", r.name));
		return "Ты стал крошечным";
	}

	private String chicken(Racer r) {
		game.cmd.run("execute at " + r.name + " run summon chicken ~ ~ ~1 {CustomName:\"Злая курица\",IsChickenJockey:1b,"
				+ "Passengers:[{id:\"minecraft:zombie\",IsBaby:1b,Health:6f,PersistenceRequired:1b}]}");
		return "Злая курица с наездником";
	}

	private String tnt(Racer r) {
		ServerPlayer p = game.player(r);
		Vec3 at = p.position();
		var tnt = game.spawn("tnt", at, "fuse:200s");
		game.later(45, () -> {
			if (tnt == null || tnt.isRemoved()) return;
			Vec3 boom = tnt.position();
			tnt.discard();
			game.powers.blast(boom, null, 4, 5, 1.0);
		});
		return "Беги от динамита!";
	}

	private String lightning(Racer r) {
		Vec3 at = game.player(r).position();
		game.cmd.sound(r.name, "entity.lightning_bolt.thunder", 1.5);
		game.later(25, () -> game.powers.strike(at, null, 4));
		return "Отойди, сейчас ударит молния!";
	}

	private String ground(ServerPlayer p, String block, String text) {
		game.replaceFloor(p.blockPosition().getX(), p.blockPosition().getZ(), 3, block, 160);
		return text;
	}

	private String swap(Racer r) {
		Racer rival = game.rival(r);
		if (rival == null) return launch(game.player(r));
		game.swap(r, rival);
		game.cmd.tell(rival.name, "yellow", "Ты поменялся местами с " + r.name);
		return "Ты теперь на месте " + rival.name;
	}

	private String villagers(Racer r) {
		for (int i = 0; i < 4; i++) {
			Vec3 at = game.player(r).position().add(random.nextDouble() * 2 - 1, 0, random.nextDouble() * 2 - 1);
			var villager = game.spawn("villager", at, "Age:" + (i % 2 == 0 ? "-24000" : "0"));
			game.later(160, () -> { if (villager != null) villager.discard(); });
		}
		for (int i = 0; i < 8; i++) {
			double pitch = 0.7 + random.nextDouble();
			game.later(i * 18, () -> game.cmd.sound(r.name, "entity.villager.no", pitch));
		}
		return "Жители очень недовольны";
	}
}
