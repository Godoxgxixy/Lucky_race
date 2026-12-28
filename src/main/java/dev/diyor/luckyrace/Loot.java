package dev.diyor.luckyrace;

import java.util.List;
import java.util.Random;
import net.minecraft.world.level.block.Block;

/** Что выпадает из блоков удачи. Шансы и списки проще всего менять здесь. */
final class Loot {
	static final String BOOTS = "leather_boots[item_model=\"luckyrace:spring_boots\",item_name=\"Ботинки-пружины\","
			+ "attribute_modifiers=[{type:\"minecraft:jump_strength\",slot:\"feet\",id:\"luckyrace:spring\",amount:0.25d,operation:\"add_value\"},"
			+ "{type:\"minecraft:armor\",slot:\"feet\",id:\"luckyrace:spring_armor\",amount:2.0d,operation:\"add_value\"}]]";

	static final String[] VANILLA_WEAPONS = {"stone_sword", "iron_sword", "iron_axe", "diamond_sword", "bow", "trident"};
	/** Этим можно победить. */
	static final Power[] POWER_WEAPONS = {
		Power.THUNDER_HAMMER, Power.CASINO_SWORD, Power.VAMPIRE_SCYTHE, Power.SURPRISE_BOW, Power.BOOMERANG};
	/** Помощь в бою, но не основное оружие. */
	static final Power[] TRICKS = {
		Power.FROST_STAFF, Power.THIEF_GLOVE, Power.MIRROR_SHIELD, Power.LIGHTNING_JAR, Power.BOUNCE_GRENADE, Power.DECOY_TOTEM};
	static final Power[] GADGETS = {
		Power.HOOK, Power.CHICKEN_CANNON, Power.REWIND_CLOCK, Power.ROCKET_PACK, Power.POCKET_BRIDGE, Power.CLOUD_JAR,
		Power.BANANA, Power.BUBBLE, Power.MAGNET};
	static final String[] ARMOR = {
		"iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots",
		"golden_chestplate", "diamond_helmet", "diamond_boots", "chainmail_chestplate"};
	static final String[] SUPPLIES = {
		"golden_apple 2", "cooked_beef 6", "snowball 16", "wind_charge 6", "totem_of_undying 1", "ender_pearl 1"};
	static final String[] TREASURE = {
		"diamond_chestplate 1", "diamond_leggings 1", "netherite_sword 1", "golden_apple 4", "totem_of_undying 1"};

	private final Game game;
	private final Random random;

	Loot(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	void open(Racer r, Block kind) {
		int roll = random.nextInt(100);
		if (kind == LuckyRace.RAINBOW) {
			rainbow(r);
		} else if (kind == LuckyRace.BLACK) {
			black(r, roll);
		} else if (kind == LuckyRace.RED) {
			if (roll < 40) weapon(r);
			else if (roll < 62) trick(r);
			else game.pranks.random(r);
		} else if (kind == LuckyRace.BLUE) {
			if (roll < 85) gadget(r);
			else game.pranks.random(r);
		} else {
			if (roll < 13) weapon(r);
			else if (roll < 22) trick(r);
			else if (roll < 42) armor(r);
			else if (roll < 65) gadget(r);
			else if (roll < 76) supply(r);
			else game.pranks.random(r);
		}
	}

	/** Либо очень хорошо, либо очень плохо. */
	private void black(Racer r, int roll) {
		if (roll < 50) {
			give(r, pick(TREASURE));
			trick(r);
			game.cmd.title(r.name, "gold", "Сокровище!", "Чёрный блок был добр");
		} else {
			game.pranks.random(r);
			game.later(30, () -> game.pranks.random(r));
		}
	}

	/** Действует сразу на всех. */
	private void rainbow(Racer opener) {
		int roll = random.nextInt(4);
		for (Racer r : List.copyOf(game.racers())) {
			game.cmd.title(r.name, "light_purple", "Радуга!", opener.name + " открыл радужный блок");
			switch (roll) {
				case 0 -> weapon(r);
				case 1 -> armor(r);
				case 2 -> gadget(r);
				default -> { if (r.place == 0) game.pranks.random(r); }
			}
		}
	}

	void weapon(Racer r) {
		r.hasWeapon = true;
		if (random.nextInt(100) < 60) {
			give(r, pick(POWER_WEAPONS));
			return;
		}
		String weapon = pick(VANILLA_WEAPONS);
		give(r, weapon + " 1");
		if (weapon.equals("bow")) give(r, "arrow 16");
	}

	void trick(Racer r) {
		give(r, pick(TRICKS));
	}

	void armor(Racer r) {
		r.hasArmor = true;
		give(r, pick(ARMOR) + " 1");
	}

	void gadget(Racer r) {
		r.hasGadget = true;
		if (random.nextInt(10) == 0) give(r, BOOTS + " 1");
		else give(r, pick(GADGETS));
	}

	void supply(Racer r) {
		give(r, pick(SUPPLIES));
	}

	/** Перед битвой каждый получает то, чего ему не досталось в гонке. */
	void balance(Racer r) {
		if (!r.hasWeapon) weapon(r);
		if (!r.hasArmor) armor(r);
		if (!r.hasGadget) trick(r);
	}

	void give(Racer r, Power power) {
		give(r, "luckyrace:" + power.id + " " + power.charges);
	}

	private void give(Racer r, String item) {
		game.cmd.run("give " + r.name + " " + item);
		game.cmd.sound(r.name, "entity.item.pickup", 1);
	}

	private <T> T pick(T[] options) {
		return options[random.nextInt(options.length)];
	}
}
