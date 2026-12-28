package dev.diyor.tower;

enum Difficulty {
	NORMAL("обычная", 1.0, 0.8, 1),
	HARD("сложная", 1.3, 1.1, 2),
	NIGHTMARE("кошмар", 1.75, 1.5, 3);

	final String title;
	final double health;
	final double damage;
	final int shards;

	Difficulty(String title, double health, double damage, int shards) {
		this.title = title;
		this.health = health;
		this.damage = damage;
		this.shards = shards;
	}
}
