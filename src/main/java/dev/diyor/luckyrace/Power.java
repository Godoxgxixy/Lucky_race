package dev.diyor.luckyrace;

/** Все предметы мода: id, сколько зарядов выдаётся, размер стака, перезарядка в тиках (20 = 1 секунда). */
public enum Power {
	// Гонка
	HOOK("hook", 1, 1, 60),
	CHICKEN_CANNON("chicken_cannon", 5, 16, 25),
	REWIND_CLOCK("rewind_clock", 2, 16, 100),
	ROCKET_PACK("rocket_pack", 3, 16, 30),
	POCKET_BRIDGE("pocket_bridge", 2, 16, 40),
	CLOUD_JAR("cloud_jar", 2, 16, 60),
	BANANA("banana", 3, 16, 20),
	BUBBLE("bubble", 1, 16, 0),
	MAGNET("magnet", 1, 16, 20),
	// Битва
	THUNDER_HAMMER("thunder_hammer", 1, 1, 160),
	CASINO_SWORD("casino_sword", 1, 1, 0),
	VAMPIRE_SCYTHE("vampire_scythe", 1, 1, 0),
	SURPRISE_BOW("surprise_bow", 1, 1, 30),
	BOOMERANG("boomerang", 1, 1, 45),
	FROST_STAFF("frost_staff", 1, 1, 140),
	THIEF_GLOVE("thief_glove", 1, 1, 160),
	MIRROR_SHIELD("mirror_shield", 1, 1, 160),
	LIGHTNING_JAR("lightning_jar", 2, 16, 40),
	BOUNCE_GRENADE("bounce_grenade", 3, 16, 30),
	DECOY_TOTEM("decoy_totem", 2, 16, 100);

	public final String id;
	public final int charges;
	public final int maxStack;
	public final int cooldown;

	Power(String id, int charges, int maxStack, int cooldown) {
		this.id = id;
		this.charges = charges;
		this.maxStack = maxStack;
		this.cooldown = cooldown;
	}

	/** Предмет с зарядами тратится при использовании. */
	public boolean consumable() {
		return maxStack > 1;
	}
}
