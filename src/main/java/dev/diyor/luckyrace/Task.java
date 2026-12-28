package dev.diyor.luckyrace;

/** Тайные задания на гонку. */
enum Task {
	CHICKEN("Попади курицей в соперника 2 раза", 2, true, Power.CHICKEN_CANNON),
	HOOK("Зацепи соперника крюком", 1, true, Power.HOOK),
	BANANA("Пусть соперник поскользнётся на твоём банане", 1, true, Power.BANANA),
	CAREFUL("Дойди до финиша, упав не больше одного раза", 1, false, null),
	RISKY("Открой 3 красных или чёрных блока", 3, false, null),
	UNLUCKY("Переживи 4 пакости", 4, false, null),
	GADGETS("Используй особые предметы 5 раз", 5, false, null);

	final String text;
	final int goal;
	final boolean needsRival;
	final Power gift;

	Task(String text, int goal, boolean needsRival, Power gift) {
		this.text = text;
		this.goal = goal;
		this.needsRival = needsRival;
		this.gift = gift;
	}
}
