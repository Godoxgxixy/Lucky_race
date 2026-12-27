package dev.diyor.luckyrace;

import java.util.Random;
import net.minecraft.world.level.block.Block;

/** Что выпадает из блоков удачи. Шансы и списки проще всего менять здесь. */
final class Loot {
	private static final String BOOTS = "leather_boots[item_model=\"luckyrace:spring_boots\",item_name=\"Ботинки-пружины\","
			+ "attribute_modifiers=[{type:\"minecraft:jump_strength\",slot:\"feet\",id:\"luckyrace:spring\",amount:0.25d,operation:\"add_value\"},"
			+ "{type:\"minecraft:armor\",slot:\"feet\",id:\"luckyrace:spring_armor\",amount:2.0d,operation:\"add_value\"}]]";

	private static final String[] VANILLA_WEAPONS = {"stone_sword", "iron_sword", "iron_axe", "diamond_sword", "bow"};
	private static final Power[] POWER_WEAPONS = {
		Power.THUNDER_HAMMER, Power.CASINO_SWORD, Power.VAMPIRE_SCYTHE, Power.FROST_STAFF, Power.THIEF_GLOVE};
	private static final Power[] GADGETS = {
		Power.HOOK, Power.CHICKEN_CANNON, Power.REWIND_CLOCK, Power.ROCKET_PACK, Power.POCKET_BRIDGE, Power.CLOUD_JAR};
	private static final String[] ARMOR = {
		"iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots",
		"golden_chestplate", "diamond_helmet", "diamond_boots", "chainmail_chestplate"};
	private static final String[] SUPPLIES = {
		"golden_apple 2", "cooked_beef 6", "snowball 16", "wind_charge 6", "totem_of_undying 1", "ender_pearl 1"};

	private final Game game;
	private final Random random;

	Loot(Game game, Random random) {
		this.game = game;
		this.random = random;
	}

	void open(Racer r, Block kind) {
		int roll = random.nextInt(100);
		if (kind == LuckyRace.RED) {
			if (roll < 60) weapon(r);
			else game.pranks.random(r);
		} else if (kind == LuckyRace.BLUE) {
			if (roll < 85) gadget(r);
			else game.pranks.random(r);
		} else {
			if (roll < 18) weapon(r);
			else if (roll < 38) armor(r);
			else if (roll < 63) gadget(r);
			else if (roll < 75) supply(r);
			else game.pranks.random(r);
		}
	}

	void weapon(Racer r) {
		r.hasWeapon = true;
		if (random.nextInt(100) < 55) {
			give(r, pick(POWER_WEAPONS));
			return;
		}
		String weapon = pick(VANILLA_WEAPONS);
		give(r, weapon + " 1");
		if (weapon.equals("bow")) give(r, "arrow 16");
	}

	void armor(Racer r) {
		r.hasArmor = true;
		give(r, pick(ARMOR) + " 1");
	}

	void gadget(Racer r) {
		r.hasGadget = true;
		if (random.nextInt(7) == 0) give(r, BOOTS + " 1");
		else give(r, pick(GADGETS));
	}

	void supply(Racer r) {
		give(r, pick(SUPPLIES));
	}

	/** Перед битвой каждый получает то, чего ему не досталось в гонке. */
	void balance(Racer r) {
		if (!r.hasWeapon) weapon(r);
		if (!r.hasArmor) armor(r);
		if (!r.hasGadget) gadget(r);
	}

	private void give(Racer r, Power power) {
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
