package dev.diyor.tower;

import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Одно испытание. Координаты внутри комнаты: x и z от -10 до 10, y = 1 это уровень пола. */
abstract class Room {
	final Run run;
	final Random random;
	int t;
	boolean done;

	Room(Run run, Random random) {
		this.run = run;
		this.random = random;
	}

	abstract String title();

	abstract String goal();

	abstract void build();

	void tick() {}

	/** ПКМ по блоку внутри комнаты. */
	void use(Hero h, BlockPos pos) {}

	Vec3 entry() {
		return run.at(0, 1, -8);
	}

	boolean combat() {
		return false;
	}

	/** Ход бота в автотесте: выполняет задание теми же действиями, что и игрок. */
	abstract void demo(Hero h);
}
