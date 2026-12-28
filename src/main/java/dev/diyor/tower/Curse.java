package dev.diyor.tower;

/** Проклятие этажа. Боевые выпадают только там, где есть мобы. */
enum Curse {
	FAST("Ярость", "Враги быстрее на 25%", true),
	TOUGH("Толстая шкура", "У врагов на 40% больше здоровья", true),
	VOLATILE("Нестабильность", "Убитые враги взрываются через секунду", true),
	STORM("Гроза", "Красные метки: туда ударит молния", false),
	HEAVY("Тяжесть", "Прыжок ниже", true),
	FOG("Мрак", "Время от времени темнеет", false),
	GLASS("Хрупкость", "Минус 3 сердца на этом этаже", false),
	SLOW("Свинцовые ноги", "Ты медленнее на 12%", false);

	final String title;
	final String text;
	final boolean combat;

	Curse(String title, String text, boolean combat) {
		this.title = title;
		this.text = text;
		this.combat = combat;
	}
}
