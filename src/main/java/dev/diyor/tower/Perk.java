package dev.diyor.tower;

/** Постоянные улучшения за осколки. Действуют только в кооперативе. */
enum Perk {
	HEALTH("Закалка", "+1 сердце", 5),
	POWER("Мастер клинка", "урон +5%", 5),
	ARMOR("Доспех предков", "броня +1", 4),
	SUPPLIES("Запасливость", "+1 золотое яблоко на старте", 3),
	MEDIC("Медик", "поднимаешь друзей на секунду быстрее", 3),
	CHOICE("Прозорливость", "ещё одна карта на выбор", 1);

	final String title;
	final String text;
	final int max;

	Perk(String title, String text, int max) {
		this.title = title;
		this.text = text;
		this.max = max;
	}

	int cost(int level) {
		return this == CHOICE ? 60 : 12 * (level + 1);
	}
}
