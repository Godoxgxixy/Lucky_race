package dev.diyor.luckyrace;

import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Пакости из блоков удачи. */
final class Pranks {
	private final Game game;
	private final Random random;

	Pranks(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	void random(Racer r) {
		ServerPlayer p = game.player(r);
		if (p == null) return;
		String text = switch (random.nextInt(8)) {
			case 0 -> anvils(r);
			case 1 -> zombies(r);
			case 2 -> cage(p);
			case 3 -> webs(p);
			case 4 -> launch(p);
			case 5 -> shuffle(p);
			case 6 -> darkness(r);
			default -> tiny(r);
		};
		game.cmd.title(r.name, "red", "Пакость!", text);
		game.cmd.sound(r.name, "entity.witch.celebrate", 1);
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
}
