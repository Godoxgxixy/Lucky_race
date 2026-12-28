package dev.diyor.tower;

enum Difficulty {
	EASY("изи", 0.5, 0.35, 1, 0),
	NORMAL("обычная", 0.75, 0.6, 2, 0),
	HARD("сложная", 1.05, 0.85, 3, 1),
	NIGHTMARE("кошмар", 1.45, 1.2, 4, 2);

	final String title;
	/** Множители здоровья врагов и всего урона по игрокам. */
	final double health;
	final double damage;
	final int shards;
	/** Насколько усложняются загадки и ловушки. */
	final int level;

	Difficulty(String title, double health, double damage, int shards, int level) {
		this.title = title;
		this.health = health;
		this.damage = damage;
		this.shards = shards;
		this.level = level;
	}

	/** Этаж (с нуля), с которого появляются проклятия. */
	int cursesFrom() {
		return this == EASY ? 99 : this == NORMAL ? 5 : 3;
	}

	/** Бесплатные спасения от смерти за забег. */
	int freeChances() {
		return this == EASY ? 3 : this == NORMAL ? 1 : 0;
	}

	/** Сколько здоровья возвращается после этажа. */
	float rest() {
		return this == EASY ? 1F : this == NORMAL ? 0.6F : 0.45F;
	}
}
